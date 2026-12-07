package com.fabian.xchat.storage;

import com.fabian.xchat.XChat;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Redis-backed storage provider.
 * Uses Redis hashes and sets for cross-server data sharing.
 *
 * Data layout in Redis:
 *   xchat:ignored:{uuid}       -> Set of ignored UUIDs
 *   xchat:spy:{uuid}           -> "1" or not set
 *   xchat:reply:{uuid}         -> target UUID string
 */
public class RedisStorageProvider implements StorageProvider {

    private final XChat plugin;
    private final String host;
    private final int port;
    private final String password;
    private final int database;
    private volatile JedisPool jedisPool;
    private final String prefix;

    public RedisStorageProvider(XChat plugin, String host, int port, String password, int database) {
        this.plugin = plugin;
        this.host = host;
        this.port = port;
        this.password = password;
        this.database = database;
        this.prefix = "xchat:";
    }

    @Override
    public void init() {
        plugin.getDebugLogger().debug("RedisStorage", "Connecting to Redis at " + host + ":" + port + " db=" + database);
        try {
            JedisPoolConfig poolConfig = new JedisPoolConfig();
            poolConfig.setMaxTotal(8);
            poolConfig.setMaxIdle(4);
            poolConfig.setMinIdle(1);
            if (password != null && !password.isEmpty()) {
                jedisPool = new JedisPool(poolConfig, host, port, 5000, password, database);
            } else {
                jedisPool = new JedisPool(poolConfig, host, port, 5000, null, database);
            }

            try (Jedis jedis = jedisPool.getResource()) {
                jedis.ping();
            }

            plugin.getDebugLogger().debug("RedisStorage", "Connected to Redis successfully");
        } catch (Exception e) {
            plugin.logError("Failed to connect to Redis: " + e.getMessage());
            plugin.getDebugLogger().debug("RedisStorage", "Redis connection failed", e);
            if (jedisPool != null) {
                try { jedisPool.close(); } catch (Exception ignored) {}
            }
            jedisPool = null;
        }
    }

    @Override
    public void shutdown() {
        JedisPool pool = this.jedisPool;
        this.jedisPool = null;
        if (pool != null) {
            pool.close();
            plugin.getDebugLogger().debug("RedisStorage", "Redis pool closed");
        }
    }

    public JedisPool getJedisPool() {
        return jedisPool;
    }

    private String key(String... parts) {
        StringBuilder sb = new StringBuilder(prefix);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(":");
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    // ── Ignore List ──

    @Override
    public Set<UUID> getIgnoredPlayers(UUID player) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return Collections.emptySet();
        try (Jedis jedis = pool.getResource()) {
            Set<String> members = jedis.smembers(key("ignored", player.toString()));
            Set<UUID> result = ConcurrentHashMap.newKeySet();
            for (String m : members) {
                try { result.add(UUID.fromString(m)); } catch (IllegalArgumentException ignored) {}
            }
            return result;
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisStorage", "Failed to get ignored players", e);
            return Collections.emptySet();
        }
    }

    @Override
    public boolean isIgnoring(UUID player, UUID target) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return false;
        try (Jedis jedis = pool.getResource()) {
            return jedis.sismember(key("ignored", player.toString()), target.toString());
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public boolean toggleIgnore(UUID player, UUID target) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return false;
        try (Jedis jedis = pool.getResource()) {
            String k = key("ignored", player.toString());
            boolean wasMember = jedis.sismember(k, target.toString());
            if (wasMember) {
                jedis.srem(k, target.toString());
                return false;
            } else {
                jedis.sadd(k, target.toString());
                return true;
            }
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisStorage", "Failed to toggle ignore", e);
            return false;
        }
    }

    @Override
    public void setIgnoring(UUID player, UUID target, boolean ignoring) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return;
        try (Jedis jedis = pool.getResource()) {
            String k = key("ignored", player.toString());
            if (ignoring) {
                jedis.sadd(k, target.toString());
            } else {
                jedis.srem(k, target.toString());
            }
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisStorage", "Failed to set ignore state", e);
        }
    }

    // ── Social Spy ──

    @Override
    public boolean isSpyEnabled(UUID player) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return false;
        try (Jedis jedis = pool.getResource()) {
            return jedis.exists(key("spy", player.toString()));
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void setSpyEnabled(UUID player, boolean enabled) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return;
        try (Jedis jedis = pool.getResource()) {
            String k = key("spy", player.toString());
            if (enabled) {
                jedis.setex(k, 86400, "1");
            } else {
                jedis.del(k);
            }
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisStorage", "Failed to set spy state", e);
        }
    }

    // ── Reply Target ──

    @Override
    public UUID getLastMessageTarget(UUID player) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return null;
        try (Jedis jedis = pool.getResource()) {
            String val = jedis.get(key("reply", player.toString()));
            if (val != null) {
                try { return UUID.fromString(val); } catch (IllegalArgumentException ignored) {}
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void setLastMessageTarget(UUID player, UUID target) {
        JedisPool pool = this.jedisPool;
        if (pool == null) return;
        try (Jedis jedis = pool.getResource()) {
            jedis.setex(key("reply", player.toString()), 86400, target.toString());
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisStorage", "Failed to set reply target", e);
        }
    }

    @Override
    public String getName() {
        return "Redis";
    }
}