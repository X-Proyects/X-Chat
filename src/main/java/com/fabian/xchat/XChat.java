package com.fabian.xchat;

import com.fabian.xapi.XAPI;
import com.fabian.xapi.config.ConfigManager;
import com.fabian.xapi.language.LanguageManager;
import com.fabian.xapi.metrics.Metrics;
import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xapi.update.UpdateChecker;
import com.fabian.xapi.utils.DebugLogger;
import com.fabian.xapi.utils.SoundUtil;
import com.fabian.xchat.bootstrap.XAPIBootstrapper;
import com.fabian.xchat.commands.CustomCommand;
import com.fabian.xchat.commands.XChatCommand;
import com.fabian.xchat.hooks.XChatExpansion;
import com.fabian.xchat.listeners.ChatListener;
import com.fabian.xchat.listeners.CommandHideListener;
import com.fabian.xchat.listeners.DeathListener;
import com.fabian.xchat.listeners.JoinLeaveListener;
import com.fabian.xchat.listeners.UnknownCommandListener;
import com.fabian.xchat.managers.BroadcastManager;
import com.fabian.xchat.managers.ChatHistoryManager;
import com.fabian.xchat.managers.DependencyManager;
import com.fabian.xchat.managers.TagsManager;
import com.fabian.xchat.messaging.MessagingService;
import com.fabian.xchat.messaging.RedisMessagingService;
import com.fabian.xchat.storage.*;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class XChat extends JavaPlugin {

    private static XChat instance;

    private static final int SPIGOT_RESOURCE_ID = 135770;
    private static final Pattern DANGEROUS_PM_TAG_PATTERN = Pattern.compile("<[/]?(?i)(click|hover|insert|font)[^>]*>");

    private Metrics metrics;
    private DebugLogger.Context debugLogger;

    public static XChat getInstance() {
        return instance;
    }

    public void logInfo(String message) {
        getLogger().info(message);
    }

    public void logError(String message) {
        getLogger().severe(message);
    }

    public void logWarning(String message) {
        getLogger().warning(message);
    }

    private LanguageManager languageManager;
    private ConfigManager configManager;
    private ChatHistoryManager chatHistoryManager;
    private BroadcastManager broadcastManager;
    private TagsManager tagsManager;
    private ChatListener chatListener;
    private StorageProvider storageProvider;
    private RedisStorageProvider redisStorage;
    private MySQLStorageProvider mysqlStorage;
    private MessagingService messagingService;
    private UpdateChecker updateChecker;
    private DependencyManager dependencyManager;
    private FileConfiguration deathsConfig;
    private File deathsFile;
    private FileConfiguration formatsConfig;
    private File formatsFile;

    private final Map<UUID, UUID> lastMessageTarget = new ConcurrentHashMap<>();
    private final Set<UUID> spyEnabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Set<UUID>> ignoredPlayers = new ConcurrentHashMap<>();
    private final List<Command> registeredCommands = new ArrayList<>();

    // Cross-server player caches
    private final Map<String, Long> crossServerPlayers = new ConcurrentHashMap<>();
    private final Map<String, UUID> crossServerPlayerUUIDs = new ConcurrentHashMap<>();
    private final Map<UUID, String> crossServerPlayerNames = new ConcurrentHashMap<>();
    private final Map<UUID, String> crossServerReplyNames = new ConcurrentHashMap<>();
    private SchedulerUtil.TaskWrapper playerListHeartbeatTask = null;
    private boolean xapiReady = false;

    @Override
    public void onLoad() {
        xapiReady = XAPIBootstrapper.ensurePresent(this);
    }

    @Override
    public void onEnable() {
        instance = this;

        if (!xapiReady) {
            xapiReady = XAPIBootstrapper.ensurePresentOnEnable(this);
        }
        if (!xapiReady) {
            getLogger().severe("X-API is required to run X-Chat. Please restart the server if X-API was just installed.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        this.debugLogger = XAPI.createDebugLogger(this, "X-Chat");
        this.debugLogger.setDebug(getConfig().getBoolean("debug", false));

        try {
            this.configManager = XAPI.createConfigManager(this, "config-code");
            loadDeathsConfig();
            loadFormatsConfig();
            this.languageManager = createLanguageManager();
            debugLogger.debug("Config", "ConfigManager and LanguageManager initialized");
        } catch (Exception e) {
            debugLogger.debug("Config", "Failed to initialize config managers", e);
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        debugLogger.debug("Dependency", "Initializing DependencyManager...");
        this.dependencyManager = new DependencyManager(this);
        this.dependencyManager.loadDependencies();

        try {
            this.chatHistoryManager = new ChatHistoryManager(this);
            debugLogger.debug("Init", "ChatHistoryManager initialized");
            this.broadcastManager = new BroadcastManager(this);
            debugLogger.debug("Init", "BroadcastManager initialized");
            this.tagsManager = new TagsManager(this);
            debugLogger.debug("Init", "TagsManager initialized");

            initCrossServerStorage();

            ColorUtils.init(getConfig());

            if (messagingService != null && messagingService.isEnabled()) {
                startPlayerListHeartbeat();
                requestCrossServerPlayerList();
            }

            XChatCommand commandExecutor = new XChatCommand(this);
            if (getCommand("xchat") != null) {
                getCommand("xchat").setExecutor(commandExecutor);
                getCommand("xchat").setTabCompleter(commandExecutor);
            }
            debugLogger.debug("Command", "Base /xchat command registered");

            registerDynamicCommands();
            debugLogger.debug("Command", "Dynamic commands registered");

            this.chatListener = new ChatListener(this);
            getServer().getPluginManager().registerEvents(this.chatListener, this);
            getServer().getPluginManager().registerEvents(new JoinLeaveListener(this), this);
            getServer().getPluginManager().registerEvents(new DeathListener(this), this);
            getServer().getPluginManager().registerEvents(new UnknownCommandListener(this), this);

            try {
                Class.forName("org.bukkit.event.player.PlayerCommandSendEvent");
                getServer().getPluginManager().registerEvents(new CommandHideListener(this), this);
                debugLogger.debug("Init", "CommandHideListener registered");
            } catch (ClassNotFoundException ignored) {}

            debugLogger.debug("Init", "All listeners registered");

            if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
                debugLogger.debug("PAPI", "PlaceholderAPI found, registering expansion");
                new XChatExpansion(this).register();
            } else {
                debugLogger.debug("PAPI", "PlaceholderAPI not found, skipping expansion");
            }

        } catch (Exception e) {
            debugLogger.debug("Init", "Failed to initialize managers", e);
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        if (getConfig().getBoolean("updates.check", true)) {
            debugLogger.debug("Update", "Update checker enabled, scheduling check");
            this.updateChecker = XAPI.createUpdateChecker(this, SPIGOT_RESOURCE_ID, this::resolveUpdateMessage);
            SchedulerUtil.runAsyncDelayed(this, () -> updateChecker.checkForUpdates(), 100L);
        }

        getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onPlayerJoin(PlayerJoinEvent event) {
                Player player = event.getPlayer();
                if (!player.isOp() && !player.hasPermission("xchat.admin")) return;
                if (!getConfig().getBoolean("updates.notify-on-join", true)) return;
                if (updateChecker == null) return;
                if (updateChecker.isUpdateAvailable()) {
                    debugLogger.debug("UpdateListener", "Notifying admin " + player.getName() + " about update");
                    String current = getDescription().getVersion();
                    String latest = updateChecker.getLatestVersion();
                    String avail = languageManager.getMessage("update-available")
                            .replace("%current%", current)
                            .replace("%latest%", latest != null ? latest : "?");
                    String dl = languageManager.getMessage("update-download")
                            .replace("%url%", updateChecker.getDownloadUrl());
                    ColorUtils.sendComponent(player, ColorUtils.format(player, avail));
                    ColorUtils.sendComponent(player, ColorUtils.format(player, dl));
                }
            }
        }, this);

        setupMetrics();

        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8] &7----------------------------------------------"));
        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8]   &aEnabled v" + getDescription().getVersion() + "! Chat is now managed."));
        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8]   &fFormat: &eMiniMessage"));
        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8] &7----------------------------------------------"));
    }

    private void loadDeathsConfig() {
        deathsFile = new File(getDataFolder(), "deaths.yml");
        if (!deathsFile.exists()) {
            saveResource("deaths.yml", false);
        }
        deathsConfig = YamlConfiguration.loadConfiguration(deathsFile);
    }

    public void reloadDeathsConfig() {
        if (deathsFile == null) {
            deathsFile = new File(getDataFolder(), "deaths.yml");
        }
        deathsConfig = YamlConfiguration.loadConfiguration(deathsFile);
    }

    private void loadFormatsConfig() {
        formatsFile = new File(getDataFolder(), "formats.yml");
        if (!formatsFile.exists()) {
            saveResource("formats.yml", false);
        }
        formatsConfig = YamlConfiguration.loadConfiguration(formatsFile);
    }

    public void reloadFormatsConfig() {
        if (formatsFile == null) {
            formatsFile = new File(getDataFolder(), "formats.yml");
        }
        formatsConfig = YamlConfiguration.loadConfiguration(formatsFile);
    }

    public FileConfiguration getFormatsConfig() {
        return formatsConfig;
    }

    public void registerDynamicCommands() {
        unregisterDynamicCommands();

        try {
            Field commandMapField = Bukkit.getServer().getClass().getDeclaredField("commandMap");
            commandMapField.setAccessible(true);
            CommandMap commandMap = (CommandMap) commandMapField.get(Bukkit.getServer());

            registerSingleDynamicCommand(commandMap, "clear-chat", "clear");
            registerSingleDynamicCommand(commandMap, "msg", "msg");
            registerSingleDynamicCommand(commandMap, "reply", "reply");
            registerSingleDynamicCommand(commandMap, "social-spy", "spy");
            registerSingleDynamicCommand(commandMap, "ignore", "ignore");
            registerSingleDynamicCommand(commandMap, "sudo", "sudo");
            registerSingleDynamicCommand(commandMap, "chatlog", "chatlog");
            registerSingleDynamicCommand(commandMap, "broadcast", "broadcast");

            for (Player player : Bukkit.getOnlinePlayers()) {
                player.updateCommands();
            }

        } catch (Exception e) {
            logError("Error registering dynamic commands via reflection: " + e.getMessage());
        }
    }

    private void registerSingleDynamicCommand(CommandMap commandMap, String configKey, String type) {
        String name = getConfig().getString("commands." + configKey + ".name");
        if (name == null || name.trim().isEmpty()) return;

        List<String> aliases = getConfig().getStringList("commands." + configKey + ".aliases");
        String permission = getConfig().getString("commands." + configKey + ".permission");

        CustomCommand customCmd = new CustomCommand(this, name, type, aliases, permission);
        commandMap.register("xchat", customCmd);
        registeredCommands.add(customCmd);
    }

    @SuppressWarnings("unchecked")
    public void unregisterDynamicCommands() {
        try {
            Field commandMapField = Bukkit.getServer().getClass().getDeclaredField("commandMap");
            commandMapField.setAccessible(true);
            CommandMap commandMap = (CommandMap) commandMapField.get(Bukkit.getServer());

            if (commandMap instanceof SimpleCommandMap) {
                SimpleCommandMap simpleCommandMap = (SimpleCommandMap) commandMap;
                Field knownCommandsField = SimpleCommandMap.class.getDeclaredField("knownCommands");
                knownCommandsField.setAccessible(true);
                Map<String, Command> knownCommands = (Map<String, Command>) knownCommandsField.get(simpleCommandMap);

                for (Command cmd : registeredCommands) {
                    knownCommands.remove(cmd.getName());
                    knownCommands.remove("xchat:" + cmd.getName());
                    for (String alias : cmd.getAliases()) {
                        knownCommands.remove(alias);
                        knownCommands.remove("xchat:" + alias);
                    }
                }
                registeredCommands.clear();
            }
        } catch (Exception e) {
            logWarning("Error unregistering dynamic commands: " + e.getMessage());
        }
    }

    // ─── Reply / SocialSpy / Ignore ───────────────────────────

    public UUID getLastMessageTarget(UUID player) {
        return lastMessageTarget.get(player);
    }

    public Map<UUID, UUID> getLastMessageTargetMap() {
        return lastMessageTarget;
    }

    public void setLastMessageTarget(UUID player, UUID target) {
        if (player != null && target != null) {
            lastMessageTarget.put(player, target);
        }
    }

    public boolean isSpyEnabled(UUID player) {
        return spyEnabled.contains(player);
    }

    public void setSpy(UUID player, boolean enabled) {
        if (player == null) return;
        if (enabled) {
            spyEnabled.add(player);
        } else {
            spyEnabled.remove(player);
        }
    }

    public boolean toggleSpy(UUID player) {
        if (spyEnabled.contains(player)) {
            spyEnabled.remove(player);
            return false;
        } else {
            spyEnabled.add(player);
            return true;
        }
    }

    public boolean toggleIgnore(UUID player, UUID target) {
        Set<UUID> ignored = ignoredPlayers.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet());
        boolean result;
        if (ignored.contains(target)) {
            ignored.remove(target);
            result = false;
        } else {
            ignored.add(target);
            result = true;
        }
        persistIgnoreChange(player, target, result);
        return result;
    }

    public void loadPlayerIgnoreCache(UUID player, Set<UUID> ignored) {
        if (player == null) return;
        Set<UUID> set = ConcurrentHashMap.newKeySet();
        if (ignored != null) {
            set.addAll(ignored);
        }
        ignoredPlayers.put(player, set);
    }

    private void persistIgnoreChange(UUID player, UUID target, boolean ignoring) {
        StorageProvider sp = this.storageProvider;
        if (sp == null) return;
        if (sp instanceof YamlStorageProvider) {
            YamlStorageProvider yaml = (YamlStorageProvider) sp;
            SchedulerUtil.runAsync(this, () -> yaml.setIgnoring(player, target, ignoring));
        } else {
            SchedulerUtil.runAsync(this, () -> sp.setIgnoring(player, target, ignoring));
        }
    }

    public void saveIgnoredPlayers() {
        if (storageProvider instanceof YamlStorageProvider) {
            ((YamlStorageProvider) storageProvider).saveIgnoredPlayers();
        }
    }

    public boolean isIgnoring(UUID player, UUID target) {
        if (player == null || target == null) return false;
        Set<UUID> ignored = ignoredPlayers.get(player);
        return ignored != null && ignored.contains(target);
    }

    public Set<UUID> getIgnoredPlayersFor(Player player) {
        return ignoredPlayers.get(player.getUniqueId());
    }

    public void cleanupPlayer(UUID player) {
        lastMessageTarget.remove(player);
        spyEnabled.remove(player);
        crossServerReplyNames.remove(player);
        if (chatHistoryManager != null) {
            chatHistoryManager.unloadPlayer(player);
        }
        if (chatListener != null) {
            chatListener.cleanupPlayer(player);
        }
        if (storageProvider != null && !(storageProvider instanceof YamlStorageProvider)) {
            ignoredPlayers.remove(player);
        }
    }

    // ─── Cross-Server Player List & Sync ──────────────────────

    public Map<String, Long> getCrossServerPlayers() {
        return crossServerPlayers;
    }

    public boolean isCrossServerPlayerOnline(String name) {
        if (name == null || name.isEmpty()) return false;
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> entry : crossServerPlayers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name) && (now - entry.getValue()) <= 90000L) {
                return true;
            }
        }
        return false;
    }

    public String getCrossServerPlayerCanonicalName(String name) {
        if (name == null || name.isEmpty()) return null;
        for (String key : crossServerPlayers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return key;
            }
        }
        return null;
    }

    public UUID getCrossServerPlayerUUID(String name) {
        if (name == null || name.isEmpty()) return null;
        return crossServerPlayerUUIDs.get(name.toLowerCase());
    }

    public String getCrossServerPlayerName(UUID uuid) {
        if (uuid == null) return null;
        return crossServerPlayerNames.get(uuid);
    }

    public void setCrossServerReplyName(UUID player, String targetName) {
        if (targetName != null) {
            crossServerReplyNames.put(player, targetName);
        } else {
            crossServerReplyNames.remove(player);
        }
    }

    public String getCrossServerReplyName(UUID player) {
        return crossServerReplyNames.get(player);
    }

    public void publishPlayerUpdate(String name, boolean join) {
        publishPlayerUpdate(name, null, join);
    }

    public void publishPlayerUpdate(String name, UUID uuid, boolean join) {
        if (messagingService != null && messagingService.isEnabled()) {
            String action = join ? "add" : "remove";
            String uuidStr = uuid != null ? uuid.toString() : "";
            messagingService.publish("playerlist", name, uuidStr, getServerName(), action);
        }
    }

    public void publishSyncState(String action, String payload) {
        if (messagingService != null && messagingService.isEnabled()) {
            messagingService.publish("sync", "", "", getServerName(), action + "|" + payload);
        }
    }

    public void requestCrossServerPlayerList() {
        if (messagingService != null && messagingService.isEnabled()) {
            messagingService.publish("playerlist", "", "", getServerName(), "request");
        }
    }

    private void startPlayerListHeartbeat() {
        if (playerListHeartbeatTask != null) {
            playerListHeartbeatTask.cancel();
            playerListHeartbeatTask = null;
        }
        playerListHeartbeatTask = SchedulerUtil.runAsyncTimer(this, () -> {
            long now = System.currentTimeMillis();
            crossServerPlayers.entrySet().removeIf(entry -> {
                if (now - entry.getValue() > 90000L) {
                    UUID removedUuid = crossServerPlayerUUIDs.remove(entry.getKey().toLowerCase());
                    if (removedUuid != null) {
                        crossServerPlayerNames.remove(removedUuid);
                    }
                    return true;
                }
                return false;
            });

            for (Player p : Bukkit.getOnlinePlayers()) {
                publishPlayerUpdate(p.getName(), p.getUniqueId(), true);
            }
        }, 6000L, 6000L);
    }

    // ─── Cross-Server Storage Init ───────────────────────────

    private boolean isMySQLDefault() {
        String host = getConfig().getString("cross-server.mysql.host", "localhost");
        int port = getConfig().getInt("cross-server.mysql.port", 3306);
        String db = getConfig().getString("cross-server.mysql.database", "xchat");
        String user = getConfig().getString("cross-server.mysql.username", "root");
        String pass = getConfig().getString("cross-server.mysql.password", "");
        return "localhost".equalsIgnoreCase(host)
                && port == 3306
                && "xchat".equalsIgnoreCase(db)
                && "root".equalsIgnoreCase(user)
                && (pass == null || pass.isEmpty());
    }

    private boolean isRedisDefault() {
        String host = getConfig().getString("cross-server.redis.host", "localhost");
        int port = getConfig().getInt("cross-server.redis.port", 6379);
        String pass = getConfig().getString("cross-server.redis.password", "");
        int db = getConfig().getInt("cross-server.redis.database", 0);
        return "localhost".equalsIgnoreCase(host)
                && port == 6379
                && (pass == null || pass.isEmpty())
                && db == 0;
    }

    private void initCrossServerStorage() {
        String storageType = getConfig().getString("cross-server.storage", "yaml");
        String serverName = getConfig().getString("cross-server.server-name", "server1");

        if ("mysql".equalsIgnoreCase(storageType) || "both".equalsIgnoreCase(storageType)) {
            if (isMySQLDefault()) {
                logWarning("Cross-server storage is set to '" + storageType + "' but MySQL connection settings are still at default values (localhost/root/empty password). Falling back to YAML. Please configure your MySQL settings in config.yml.");
                storageType = ("both".equalsIgnoreCase(getConfig().getString("cross-server.storage", "yaml"))) ? "redis" : "yaml";
            } else {
                String host = getConfig().getString("cross-server.mysql.host", "localhost");
                int port = getConfig().getInt("cross-server.mysql.port", 3306);
                String db = getConfig().getString("cross-server.mysql.database", "xchat");
                String user = getConfig().getString("cross-server.mysql.username", "root");
                String pass = getConfig().getString("cross-server.mysql.password", "");

                mysqlStorage = new MySQLStorageProvider(this, host, port, db, user, pass);
                mysqlStorage.init();
                debugLogger.debug("Init", "MySQL storage initialized");
            }
        }

        if ("redis".equalsIgnoreCase(storageType) || "both".equalsIgnoreCase(storageType)) {
            if (isRedisDefault()) {
                logWarning("Cross-server storage is set to '" + storageType + "' but Redis connection settings are still at default values (localhost/empty password). Falling back to YAML. Please configure your Redis settings in config.yml.");
                storageType = "yaml";
            } else {
                String host = getConfig().getString("cross-server.redis.host", "localhost");
                int port = getConfig().getInt("cross-server.redis.port", 6379);
                String pass = getConfig().getString("cross-server.redis.password", "");
                int db = getConfig().getInt("cross-server.redis.database", 0);

                redisStorage = new RedisStorageProvider(this, host, port, pass, db);
                redisStorage.init();
                debugLogger.debug("Init", "Redis storage initialized");
            }
        }

        if ("mysql".equalsIgnoreCase(storageType)) {
            storageProvider = mysqlStorage;
            debugLogger.debug("Init", "Storage provider: MySQL");
        } else if ("redis".equalsIgnoreCase(storageType)) {
            storageProvider = redisStorage;
            debugLogger.debug("Init", "Storage provider: Redis");
        } else if ("both".equalsIgnoreCase(storageType)) {
            storageProvider = mysqlStorage;
            debugLogger.debug("Init", "Storage provider: MySQL (Redis for messaging)");
        } else {
            YamlStorageProvider yaml = new YamlStorageProvider(this);
            yaml.init();
            yaml.loadIgnoredPlayersInto(ignoredPlayers);
            storageProvider = yaml;
            debugLogger.debug("Init", "Storage provider: YAML (default)");
        }

        if (redisStorage != null && getConfig().getBoolean("cross-server.messaging.enabled", true)) {
            messagingService = new RedisMessagingService(this, redisStorage, serverName);
            messagingService.init();

            messagingService.onMessage((channel, senderName, senderUUID, originServer, message) -> {
                handleIncomingCrossServerMessage(channel, senderName, senderUUID, originServer, message);
            });

            debugLogger.debug("Init", "Messaging service: Redis pub/sub (server=" + serverName + ")");
        } else {
            debugLogger.debug("Init", "Messaging service: disabled (local-only)");
        }
    }

    public void reinitCrossServer() {
        debugLogger.debug("Init", "Reinitializing cross-server storage and messaging...");

        if (playerListHeartbeatTask != null) {
            playerListHeartbeatTask.cancel();
            playerListHeartbeatTask = null;
        }
        if (messagingService != null) {
            messagingService.shutdown();
            messagingService = null;
        }
        if (storageProvider != null) {
            storageProvider.shutdown();
            storageProvider = null;
        }
        if (mysqlStorage != null) {
            mysqlStorage.shutdown();
            mysqlStorage = null;
        }
        if (redisStorage != null) {
            redisStorage.shutdown();
            redisStorage = null;
        }

        initCrossServerStorage();

        crossServerPlayers.clear();
        crossServerPlayerUUIDs.clear();
        crossServerPlayerNames.clear();
        if (messagingService != null && messagingService.isEnabled()) {
            startPlayerListHeartbeat();
            requestCrossServerPlayerList();
        }

        // Reload online players' ignore/spy caches if switched to DB storage
        if (storageProvider != null && !(storageProvider instanceof YamlStorageProvider)) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                UUID uuid = online.getUniqueId();
                SchedulerUtil.runAsync(this, () -> {
                    boolean spy = storageProvider.isSpyEnabled(uuid);
                    Set<UUID> ignored = storageProvider.getIgnoredPlayers(uuid);
                    SchedulerUtil.runTask(this, () -> {
                        if (online.isOnline()) {
                            setSpy(uuid, spy);
                            loadPlayerIgnoreCache(uuid, ignored);
                        }
                    });
                });
            }
        }

        ColorUtils.init(getConfig());
        debugLogger.debug("Init", "Cross-server reinitialized");
    }

    private LanguageManager createLanguageManager() {
        String lang = getConfig().getString("settings.language", "en");
        String prefix = getConfig().getString("settings.prefix", "");
        return XAPI.createLanguageManager(this, lang, prefix, true, "es", "en", "pt", "ja", "ru", "custom");
    }

    public void reloadLanguageManager() {
        if (this.languageManager == null) {
            this.languageManager = createLanguageManager();
        } else {
            String lang = getConfig().getString("settings.language", "en");
            String prefix = getConfig().getString("settings.prefix", "");
            this.languageManager.reload(lang, prefix);
        }
    }

    // ─── Getters ─────────────────────────────────────────────

    public DebugLogger.Context getDebugLogger() {
        if (debugLogger == null) {
            debugLogger = XAPI.createDebugLogger(this, "X-Chat");
        }
        return debugLogger;
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public ChatHistoryManager getChatHistoryManager() {
        return chatHistoryManager;
    }

    public BroadcastManager getBroadcastManager() {
        return broadcastManager;
    }

    public UpdateChecker getUpdateChecker() {
        return updateChecker;
    }

    private String resolveUpdateMessage(String key) {
        LanguageManager lang = getLanguageManager();
        if (lang == null) return null;
        String raw = lang.getRawMessage(key);
        if (raw == null || raw.isEmpty()) return null;
        String prefix = getConfig().getString("settings.prefix", "");
        if (prefix != null) {
            raw = raw.replace("%prefix%", prefix);
        }
        return raw;
    }

    public StorageProvider getStorageProvider() {
        return storageProvider;
    }

    public String getServerName() {
        return getConfig().getString("cross-server.server-name", "server1");
    }

    // ─── Cross-Server Message Handler ────────────────────────

    private void handleIncomingCrossServerMessage(String channel, String senderName, String senderUUID, String originServer, String message) {
        debugLogger.debug("CrossServer", "Received [" + channel + "] from " + originServer + ": " + senderName + " -> " + message.substring(0, Math.min(message.length(), 80)));

        boolean showPrefix = getConfig().getBoolean("cross-server.server-prefix.enabled", true);
        String serverPrefixFormat = getConfig().getString("cross-server.server-prefix.format", "&8[&e{server}&8] ");
        String serverPrefix = showPrefix ? ChatColor.translateAlternateColorCodes('&',
                serverPrefixFormat.replace("{server}", originServer)) : "";

        switch (channel) {
            case "chat": {
                String[] parts = message.split("\n", 3);
                String legacyMessage = parts[0];
                String jsonComponent = (parts.length > 1 && !parts[1].isEmpty()) ? parts[1] : null;
                String preMentionRaw = (parts.length > 2 && !parts[2].isEmpty()) ? parts[2] : null;

                if (preMentionRaw != null && getConfig().getBoolean("chat-settings.mentions.enabled", true)) {
                    processCrossServerMentions(preMentionRaw);
                }

                UUID senderUuid = null;
                try { senderUuid = UUID.fromString(senderUUID); } catch (IllegalArgumentException ignored) {}

                boolean displayed = false;
                if (jsonComponent != null && ColorUtils.isPaperAdventureAvailable()) {
                    try {
                        Component comp = GsonComponentSerializer.gson().deserialize(jsonComponent);
                        Component prefixComp = LegacyComponentSerializer.legacySection().deserialize(serverPrefix);
                        Component finalComp = Component.text().append(prefixComp).append(comp).build();

                        for (Player p : Bukkit.getOnlinePlayers()) {
                            if (senderUuid != null && isIgnoring(p.getUniqueId(), senderUuid)) continue;
                            p.sendMessage(finalComp);
                        }
                        displayed = true;
                    } catch (Throwable t) {
                        logWarning("[X-Chat] Failed to deserialize cross-server JSON component, falling back to legacy. Error: " + t.getMessage());
                        debugLogger.debug("CrossServer", "JSON deserialize failed", t);
                    }
                }

                if (!displayed) {
                    String displayMessage = legacyMessage;
                    if (preMentionRaw != null && !ColorUtils.isPaperAdventureAvailable()) {
                        String processedRaw = reprocessCrossServerLinks(preMentionRaw);
                        if (!processedRaw.equals(preMentionRaw)) {
                            String simpleFormat = "<gray>" + senderName + " <dark_gray>» " + processedRaw;
                            displayMessage = ColorUtils.toLegacyString(
                                    MiniMessage.miniMessage().deserialize(simpleFormat));
                        }
                    }

                    String finalDisplay = serverPrefix + displayMessage;
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (senderUuid != null && isIgnoring(p.getUniqueId(), senderUuid)) continue;
                        p.sendMessage(finalDisplay);
                    }
                    Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(finalDisplay));

                    if (chatHistoryManager != null && senderUuid != null) {
                        chatHistoryManager.addMessage(senderUuid, ChatColor.stripColor(finalDisplay));
                    }
                } else {
                    String consoleLine = serverPrefix + legacyMessage;
                    Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(consoleLine));
                    if (chatHistoryManager != null && senderUuid != null) {
                        chatHistoryManager.addMessage(senderUuid, ChatColor.stripColor(consoleLine));
                    }
                }

                if (storageProvider != null && senderUuid != null) {
                    final UUID logUuid = senderUuid;
                    SchedulerUtil.runAsync(this, () ->
                            storageProvider.saveChatLog(logUuid, senderName, originServer, legacyMessage));
                }
                break;
            }
            case "pm": {
                String[] pmParts = message.split("\\|", 3);
                if (pmParts.length == 3) {
                    String targetName = pmParts[0];
                    String pmSenderName = pmParts[1];
                    String pmContent = pmParts[2];

                    Player target = Bukkit.getPlayer(targetName);
                    if (target != null && target.isOnline()) {
                        UUID senderUuid = null;
                        try { senderUuid = UUID.fromString(senderUUID); } catch (IllegalArgumentException ignored) {}

                        if (senderUuid != null && isIgnoring(target.getUniqueId(), senderUuid)) {
                            return;
                        }

                        // Strip any potentially dangerous interactive MiniMessage tags in PM body
                        String safeContent = DANGEROUS_PM_TAG_PATTERN.matcher(pmContent).replaceAll("");

                        String receiverMsg = getLanguageManager().getMessage("msg-format-receiver")
                                .replace("%sender%", pmSenderName)
                                .replace("%message%", safeContent);

                        if (getConfig().getBoolean("chat-settings.interactive-name.enabled")) {
                            List<String> hoverLines = getConfig().getStringList("chat-settings.interactive-name.hover-text");
                            String clickValue = getConfig().getString("chat-settings.interactive-name.click-value", "/msg %player_name% ");
                            String clickAction = getConfig().getString("chat-settings.interactive-name.click-action", "SUGGEST_COMMAND");

                            StringBuilder hoverBuilder = new StringBuilder();
                            for (String line : hoverLines) {
                                String resolved = line.replace("%player_name%", pmSenderName);
                                resolved = ColorUtils.applyPapi(target, resolved);
                                if (hoverBuilder.length() > 0) hoverBuilder.append("<newline>");
                                hoverBuilder.append(resolved);
                            }
                            hoverBuilder.append("<newline><gray>Server: <white>").append(originServer).append("</white>");
                            String hoverText = hoverBuilder.toString();
                            String resolvedClickValue = clickValue.replace("%player_name%", pmSenderName);
                            String wrappedName = "<hover:show_text:'" + hoverText + "'><click:" + clickAction.toLowerCase() + ":'" + resolvedClickValue + "'>" + pmSenderName + "</click></hover>";
                            receiverMsg = receiverMsg.replace(pmSenderName, wrappedName);
                        }

                        ColorUtils.sendComponent(target, ColorUtils.format(target, receiverMsg));

                        setCrossServerReplyName(target.getUniqueId(), pmSenderName);
                        if (senderUuid != null) {
                            setLastMessageTarget(target.getUniqueId(), senderUuid);
                        } else {
                            getLastMessageTargetMap().remove(target.getUniqueId());
                        }

                        String spyMsg = getLanguageManager().getMessage("social-spy-format")
                                .replace("%sender%", pmSenderName)
                                .replace("%target%", target.getName())
                                .replace("%message%", MiniMessage.miniMessage().escapeTags(safeContent));
                        String spyLegacy = ColorUtils.toLegacyString(ColorUtils.format(null, spyMsg));
                        for (Player p : Bukkit.getOnlinePlayers()) {
                            if (p.hasPermission("xchat.command.spy") && isSpyEnabled(p.getUniqueId())
                                    && !p.getUniqueId().equals(target.getUniqueId())) {
                                p.sendMessage(spyLegacy);
                            }
                        }
                    }
                }
                break;
            }
            case "spy": {
                // Already §-formatted by origin server
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("xchat.command.spy") && isSpyEnabled(p.getUniqueId())) {
                        p.sendMessage(message);
                    }
                }
                break;
            }
            case "broadcast": {
                handleIncomingBroadcast(message, serverPrefix);
                break;
            }
            case "join":
            case "quit": {
                if (!getConfig().getBoolean("cross-server.join-quit.enabled", true)) break;
                dispatchCrossServerFormattedLine(message);
                break;
            }
            case "playerlist": {
                handlePlayerListMessage(senderName, senderUUID, message, originServer);
                break;
            }
            case "sync": {
                handleSyncMessage(message);
                break;
            }
            default:
                debugLogger.debug("CrossServer", "Unknown channel: " + channel);
                break;
        }
    }

    private void handleIncomingBroadcast(String message, String serverPrefix) {
        String[] lines = message.split("\n", -1);
        if (lines.length >= 4 && "J".equals(lines[0])) {
            boolean usePrefix = "1".equals(lines[1]);
            int count = 0;
            try { count = Integer.parseInt(lines[2]); } catch (NumberFormatException ignored) {}
            if (count > 0 && lines.length >= 3 + count) {
                String bcPrefix = usePrefix ? serverPrefix : "";
                Component prefixComp = bcPrefix.isEmpty()
                        ? Component.empty()
                        : LegacyComponentSerializer.legacySection().deserialize(bcPrefix);

                for (int i = 0; i < count; i++) {
                    String legacyLine = lines[3 + i];
                    String jsonLine = (3 + count + i < lines.length) ? lines[3 + count + i] : "";
                    if (legacyLine.isEmpty() && jsonLine.isEmpty()) continue;

                    boolean sentJson = false;
                    if (!jsonLine.isEmpty() && ColorUtils.isPaperAdventureAvailable()) {
                        try {
                            Component comp = GsonComponentSerializer.gson().deserialize(jsonLine);
                            Component full = prefixComp.append(comp);
                            for (Player p : Bukkit.getOnlinePlayers()) {
                                p.sendMessage(full);
                            }
                            Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(bcPrefix + legacyLine));
                            sentJson = true;
                        } catch (Throwable ignored) {}
                    }
                    if (!sentJson) {
                        String bcMsg = bcPrefix + legacyLine;
                        for (Player p : Bukkit.getOnlinePlayers()) {
                            p.sendMessage(bcMsg);
                        }
                        Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(bcMsg));
                    }
                }
                return;
            }
        }

        // Legacy fallback format
        boolean usePrefix = true;
        int startIdx = 0;
        if (lines.length > 0 && (lines[0].equals("0") || lines[0].equals("1"))) {
            usePrefix = lines[0].equals("1");
            startIdx = 1;
        }
        String bcPrefix = usePrefix ? serverPrefix : "";
        for (int i = startIdx; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) continue;
            String bcMsg = bcPrefix + line;
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(bcMsg);
            }
            Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(bcMsg));
        }
    }

    private void dispatchCrossServerFormattedLine(String payload) {
        String[] parts = payload.split("\n", 2);
        String legacy = parts[0];
        String json = (parts.length > 1 && !parts[1].isEmpty()) ? parts[1] : null;

        if (json != null && ColorUtils.isPaperAdventureAvailable()) {
            try {
                Component comp = GsonComponentSerializer.gson().deserialize(json);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendMessage(comp);
                }
                Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(legacy));
                return;
            } catch (Throwable ignored) {}
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(legacy);
        }
        Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(legacy));
    }

    private void handleSyncMessage(String message) {
        String[] parts = message.split("\\|");
        if (parts.length < 3) return;
        String action = parts[0];
        try {
            switch (action) {
                case "ignore": {
                    if (parts.length < 4) return;
                    UUID player = UUID.fromString(parts[1]);
                    UUID target = UUID.fromString(parts[2]);
                    boolean ignoring = "1".equals(parts[3]);
                    Set<UUID> set = ignoredPlayers.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet());
                    if (ignoring) set.add(target);
                    else set.remove(target);
                    break;
                }
                case "spy": {
                    UUID player = UUID.fromString(parts[1]);
                    boolean enabled = "1".equals(parts[2]);
                    setSpy(player, enabled);
                    break;
                }
                case "reply": {
                    UUID player = UUID.fromString(parts[1]);
                    UUID target = UUID.fromString(parts[2]);
                    setLastMessageTarget(player, target);
                    break;
                }
                default:
                    break;
            }
        } catch (IllegalArgumentException ignored) {}
    }

    private void handlePlayerListMessage(String playerName, String playerUuidStr, String action, String originServer) {
        UUID uuid = null;
        if (playerUuidStr != null && !playerUuidStr.isEmpty()) {
            try { uuid = UUID.fromString(playerUuidStr); } catch (IllegalArgumentException ignored) {}
        }
        switch (action) {
            case "add":
            case "response":
                if (!playerName.isEmpty()) {
                    crossServerPlayers.put(playerName, System.currentTimeMillis());
                    if (uuid != null) {
                        crossServerPlayerUUIDs.put(playerName.toLowerCase(), uuid);
                        crossServerPlayerNames.put(uuid, playerName);
                    }
                    debugLogger.debug("CrossServer", "Player list: added " + playerName + " from " + originServer);
                }
                break;
            case "remove":
                if (!playerName.isEmpty()) {
                    crossServerPlayers.remove(playerName);
                    UUID removed = crossServerPlayerUUIDs.remove(playerName.toLowerCase());
                    if (removed != null) {
                        crossServerPlayerNames.remove(removed);
                    }
                    debugLogger.debug("CrossServer", "Player list: removed " + playerName);
                }
                break;
            case "request":
                for (Player p : Bukkit.getOnlinePlayers()) {
                    publishPlayerUpdate(p.getName(), p.getUniqueId(), true);
                }
                debugLogger.debug("CrossServer", "Player list: responded to request from " + originServer);
                break;
            default:
                debugLogger.debug("CrossServer", "Unknown playerlist action: " + action);
                break;
        }
    }

    private boolean processCrossServerMentions(String rawMessage) {
        boolean requireSymbol = getConfig().getBoolean("chat-settings.mentions.require-symbol", false);
        String symbol = getConfig().getString("chat-settings.mentions.symbol", "@");
        boolean found = false;

        List<Player> onlinePlayers = new ArrayList<>(Bukkit.getOnlinePlayers());
        onlinePlayers.sort((p1, p2) -> Integer.compare(p2.getName().length(), p1.getName().length()));

        for (Player target : onlinePlayers) {
            String name = target.getName();
            String trigger = requireSymbol ? Pattern.quote(symbol + name) : "\\b" + Pattern.quote(name) + "\\b";
            Pattern pattern = Pattern.compile(trigger, Pattern.CASE_INSENSITIVE);
            Matcher matcher = pattern.matcher(rawMessage);
            if (matcher.find()) {
                found = true;
                SchedulerUtil.runForPlayer(this, target, () -> {
                    if (!target.isOnline()) return;
                    String soundName = getConfig().getString("chat-settings.mentions.sound", "ENTITY_EXPERIENCE_ORB_PICKUP");
                    float vol = (float) getConfig().getDouble("chat-settings.mentions.volume", 1.0);
                    float pitch = (float) getConfig().getDouble("chat-settings.mentions.pitch", 1.5);
                    SoundUtil.play(target, soundName, vol, pitch);
                });
            }
        }
        return found;
    }

    private String reprocessCrossServerLinks(String rawMessage) {
        Pattern urlPattern = Pattern.compile("(?i)\\b(https?://|www\\.)\\S+\\b");
        Matcher urlMatcher = urlPattern.matcher(rawMessage);
        StringBuffer sb = new StringBuffer();
        while (urlMatcher.find()) {
            String url = urlMatcher.group();
            String replacement = "<underlined><blue>" + url + "</blue></underlined>";
            urlMatcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        urlMatcher.appendTail(sb);
        return sb.toString();
    }

    public MessagingService getMessagingService() {
        return messagingService;
    }

    public TagsManager getTagsManager() {
        return tagsManager;
    }

    public FileConfiguration getDeathsConfig() {
        return deathsConfig;
    }

    @Override
    public void onDisable() {
        if (!xapiReady) {
            Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                    "&8[&bX-Chat&8] &7----------------------------------------------"));
            Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                    "&8[&bX-Chat&8]   &cDisabled v" + getDescription().getVersion() + "! (Waiting for X-API)"));
            Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                    "&8[&bX-Chat&8] &7----------------------------------------------"));
            return;
        }

        if (debugLogger != null) {
            debugLogger.debug("Init", "Plugin disabling...");
        }

        if (metrics != null) {
            try {
                metrics.shutdown();
            } catch (Exception ignored) {}
            metrics = null;
        }

        if (messagingService != null && messagingService.isEnabled()) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (messagingService instanceof RedisMessagingService) {
                    ((RedisMessagingService) messagingService).publishSync(
                            "playerlist", p.getName(), p.getUniqueId().toString(), getServerName(), "remove");
                }
            }
        }

        if (playerListHeartbeatTask != null) {
            playerListHeartbeatTask.cancel();
            playerListHeartbeatTask = null;
        }

        if (messagingService != null) {
            messagingService.shutdown();
        }
        if (storageProvider != null) {
            storageProvider.shutdown();
        }
        if (mysqlStorage != null && storageProvider != mysqlStorage) {
            mysqlStorage.shutdown();
        }
        if (redisStorage != null && storageProvider != redisStorage) {
            redisStorage.shutdown();
        }
        if (chatHistoryManager != null) {
            chatHistoryManager.shutdown();
        }
        if (broadcastManager != null) {
            broadcastManager.stop();
        }
        unregisterDynamicCommands();
        DebugLogger.unregister(this);

        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8] &7----------------------------------------------"));
        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8]   &cDisabled v" + getDescription().getVersion() + "! Out."));
        Bukkit.getConsoleSender().sendMessage(ChatColor.translateAlternateColorCodes('&',
                "&8[&bX-Chat&8] &7----------------------------------------------"));
    }

    private void setupMetrics() {
        if (getConfig().getBoolean("settings.metrics", true)) {
            try {
                metrics = XAPI.createMetrics(this, 31664);
            } catch (Exception e) {
                logWarning("Could not start bStats Metrics: " + e.getMessage());
            }
        }
    }
}