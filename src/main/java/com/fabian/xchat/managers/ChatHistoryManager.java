package com.fabian.xchat.managers;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xchat.XChat;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

public class ChatHistoryManager {

    private final XChat plugin;
    private final Map<UUID, Queue<String>> historyMap = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Object> fileLocks = new ConcurrentHashMap<>();
    private DateTimeFormatter formatter;
    private int maxMessages;
    private int saveInterval;
    private boolean enabled;
    private SchedulerUtil.TaskWrapper saveTask;

    public ChatHistoryManager(XChat plugin) {
        this.plugin = plugin;
        loadSettings();
    }

    public void loadSettings() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }

        this.enabled = plugin.getConfig().getBoolean("chat-history.enabled", true);
        this.maxMessages = Math.max(1, plugin.getConfig().getInt("chat-history.max-messages", 100));
        this.saveInterval = plugin.getConfig().getInt("chat-history.save-interval", 300);
        String formatString = plugin.getConfig().getString("chat-history.timestamp-format", "yyyy-MM-dd HH:mm:ss");

        DateTimeFormatter tempFormatter;
        try {
            tempFormatter = DateTimeFormatter.ofPattern(formatString);
        } catch (IllegalArgumentException e) {
            plugin.logWarning("Invalid date format in config.yml: " + formatString + ". Using the default value.");
            tempFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        }
        this.formatter = tempFormatter;

        if (enabled && saveInterval > 0) {
            saveTask = SchedulerUtil.runAsyncTimer(plugin, this::saveAllToDisk, saveInterval * 20L, saveInterval * 20L);
        }
    }

    public void reload() {
        saveAllToDisk();
        loadSettings();
    }

    public void shutdown() {
        if (saveTask != null) {
            saveTask.cancel();
            saveTask = null;
        }
        saveAllToDisk();
        historyMap.clear();
        fileLocks.clear();
    }

    public void addMessage(UUID player, String message) {
        if (!enabled || player == null || message == null) return;
        plugin.getDebugLogger().debug("ChatHistory", "Adding message for " + player);

        Queue<String> queue = historyMap.computeIfAbsent(player, k -> new ConcurrentLinkedQueue<>());

        String timestampedMessage = "[" + LocalDateTime.now().format(formatter) + "] " + message;
        queue.add(timestampedMessage);

        while (queue.size() > maxMessages) {
            queue.poll();
        }

        if (saveInterval == 0) {
            SchedulerUtil.runAsync(plugin, () -> saveToDisk(player));
        }
    }

    public List<String> getHistory(UUID player) {
        Queue<String> queue = historyMap.get(player);
        return queue != null ? new ArrayList<>(queue) : new ArrayList<>();
    }

    public int getHistorySize(UUID player) {
        Queue<String> queue = historyMap.get(player);
        return queue != null ? queue.size() : 0;
    }

    public void unloadPlayer(UUID player) {
        if (!enabled || player == null) return;
        plugin.getDebugLogger().debug("ChatHistory", "Unloading player history: " + player);
        Queue<String> queue = historyMap.remove(player);
        if (queue != null && !queue.isEmpty()) {
            List<String> snapshot = new ArrayList<>(queue);
            SchedulerUtil.runAsync(plugin, () -> {
                saveSnapshotToDisk(player, snapshot);
                fileLocks.remove(player);
            });
        } else {
            fileLocks.remove(player);
        }
    }

    public void saveAllToDisk() {
        if (!enabled) return;
        plugin.getDebugLogger().debug("ChatHistory", "Saving all history to disk (" + historyMap.size() + " players)");
        for (UUID uuid : historyMap.keySet()) {
            saveToDisk(uuid);
        }
    }

    public void loadPlayer(UUID player) {
        if (!enabled || player == null) return;
        plugin.getDebugLogger().debug("ChatHistory", "Loading player history: " + player);
        SchedulerUtil.runAsync(plugin, () -> loadPlayerSync(player));
    }

    public void loadPlayerAsync(UUID player, Consumer<List<String>> callback) {
        if (!enabled || player == null) {
            if (callback != null) callback.accept(Collections.emptyList());
            return;
        }
        List<String> inMemory = getHistory(player);
        if (!inMemory.isEmpty()) {
            if (callback != null) callback.accept(inMemory);
            return;
        }
        SchedulerUtil.runAsync(plugin, () -> {
            List<String> loaded = loadPlayerSync(player);
            if (callback != null) {
                SchedulerUtil.runTask(plugin, () -> callback.accept(loaded));
            }
        });
    }

    private List<String> loadPlayerSync(UUID player) {
        File file = new File(new File(plugin.getDataFolder(), "players/history"), player.toString() + ".yml");
        if (!file.exists()) {
            return Collections.emptyList();
        }
        synchronized (fileLocks.computeIfAbsent(player, k -> new Object())) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            List<String> history = config.getStringList("history");
            if (!history.isEmpty()) {
                historyMap.put(player, new ConcurrentLinkedQueue<>(history));
            }
            return new ArrayList<>(history);
        }
    }

    private void saveToDisk(UUID player) {
        Queue<String> queue = historyMap.get(player);
        if (queue == null) return;
        saveSnapshotToDisk(player, new ArrayList<>(queue));
    }

    private void saveSnapshotToDisk(UUID player, List<String> currentHistory) {
        plugin.getDebugLogger().debug("ChatHistory", "Saving history for " + player + " (" + currentHistory.size() + " messages)");

        File dataFolder = new File(plugin.getDataFolder(), "players/history");
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        File file = new File(dataFolder, player.toString() + ".yml");
        YamlConfiguration config = new YamlConfiguration();
        config.set("history", currentHistory);
        config.set("last-updated", LocalDateTime.now().format(formatter));

        synchronized (fileLocks.computeIfAbsent(player, k -> new Object())) {
            try {
                config.save(file);
            } catch (IOException e) {
                plugin.logWarning("Could not save history for " + player + ": " + e.getMessage());
            }
        }
    }
}
