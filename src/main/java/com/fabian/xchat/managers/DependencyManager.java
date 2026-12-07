package com.fabian.xchat.managers;

import com.fabian.xapi.XAPI;
import com.fabian.xchat.XChat;

public class DependencyManager {

    private final XChat plugin;

    public DependencyManager(XChat plugin) {
        this.plugin = plugin;
    }

    public void loadDependencies() {
        plugin.getDebugLogger().debug("DependencyManager", "Starting dependency load via X-API...");
        try {
            plugin.getLogger().info("Loading runtime dependencies via X-API...");
            loadAdventureDependencies();

            // Always load Redis/MySQL libs (they are small and enable /xchat reload to switch storage)
            loadRedisDependencies();
            loadMySQLDependencies();

            plugin.getDebugLogger().debug("DependencyManager", "All dependencies loaded successfully");
            plugin.getLogger().info("All dependencies loaded successfully!");
        } catch (Exception e) {
            plugin.getDebugLogger().debug("DependencyManager", "Failed to load runtime libraries!", e);
            plugin.getLogger().severe("Failed to load runtime libraries! " + e.getMessage());
        }
    }

    private void loadAdventureDependencies() {
        // X-API loads Adventure 4.17.0 once during onLoad() (or skips if Paper 1.19+ already bundles it)
        XAPI.loadAdventureLibraries();
    }

    private void loadRedisDependencies() {
        XAPI.loadLibrary("redis.clients", "jedis", "5.1.0");
        plugin.getDebugLogger().debug("DependencyManager", "Jedis loaded for Redis support");
    }

    private void loadMySQLDependencies() {
        XAPI.loadLibrary("org.apache.commons", "commons-pool2", "2.12.0");
        plugin.getDebugLogger().debug("DependencyManager", "Commons Pool2 loaded (required by HikariCP)");

        XAPI.loadLibrary("com.zaxxer", "HikariCP", "5.1.0");
        plugin.getDebugLogger().debug("DependencyManager", "HikariCP loaded for MySQL support");

        XAPI.loadLibrary("com.mysql", "mysql-connector-j", "8.4.0");
        plugin.getDebugLogger().debug("DependencyManager", "MySQL Connector loaded");
    }
}