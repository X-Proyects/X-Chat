package com.fabian.xchat.messaging;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xchat.XChat;
import com.fabian.xchat.storage.RedisStorageProvider;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPubSub;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Redis pub/sub messaging service for cross-server communication.
 *
 * Channels used:
 *   xchat:chat       — public chat messages
 *   xchat:pm         — private messages
 *   xchat:spy        — social spy messages
 *   xchat:broadcast  — cross-server broadcasts
 *   xchat:join       — join messages
 *   xchat:quit       — quit messages
 *   xchat:playerlist — cross-server player list sync
 *   xchat:sync       — cross-server state sync (ignore, spy, reply)
 *
 * Message format (pipe-delimited):
 *   serverName|senderUUID|senderName|message
 */
public class RedisMessagingService implements MessagingService {

    private final XChat plugin;
    private final RedisStorageProvider redisStorage;
    private final String serverName;
    private final String channelPrefix;

    private Thread subscriberThread;
    private volatile JedisPubSub activePubSub;
    private volatile boolean running = false;
    private volatile MessageHandler messageHandler;
    private final ConcurrentLinkedQueue<String[]> inboundQueue = new ConcurrentLinkedQueue<>();
    private SchedulerUtil.TaskWrapper inboundProcessorTask;

    public RedisMessagingService(XChat plugin, RedisStorageProvider redisStorage, String serverName) {
        this.plugin = plugin;
        this.redisStorage = redisStorage;
        this.serverName = serverName;
        this.channelPrefix = "xchat:";
    }

    @Override
    public void init() {
        if (redisStorage.getJedisPool() == null) {
            plugin.getDebugLogger().debug("RedisMessaging", "Redis pool is null, messaging disabled");
            return;
        }

        running = true;
        subscriberThread = new Thread(this::subscriberLoop, "XChat-Redis-Subscriber");
        subscriberThread.setDaemon(true);
        subscriberThread.start();

        // Process inbound messages via Folia-safe SchedulerUtil (main thread / global region)
        inboundProcessorTask = SchedulerUtil.runRegionTimer(plugin, null, () -> {
            if (!running) return;
            String[] msg;
            while ((msg = inboundQueue.poll()) != null) {
                try {
                    if (messageHandler != null) {
                        messageHandler.onMessage(msg[0], msg[1], msg[2], msg[3], msg[4]);
                    }
                } catch (Throwable t) {
                    plugin.getDebugLogger().debug("RedisMessaging", "Error processing inbound message", t);
                }
            }
        }, 1L, 1L);

        plugin.getDebugLogger().debug("RedisMessaging", "Redis pub/sub subscriber started (server=" + serverName + ")");
    }

    private void subscriberLoop() {
        while (running) {
            JedisPool pool = redisStorage.getJedisPool();
            if (pool == null) {
                break;
            }
            try (Jedis jedis = pool.getResource()) {
                JedisPubSub pubSub = new JedisPubSub() {
                    @Override
                    public void onMessage(String channel, String message) {
                        String type = channel.substring(channelPrefix.length());
                        String[] parts = message.split("\\|", 4);
                        if (parts.length == 4) {
                            String originServer = parts[0];
                            if (originServer.equals(serverName)) return;
                            inboundQueue.offer(new String[]{type, parts[2], parts[1], parts[0], parts[3]});
                        }
                    }

                    @Override
                    public void onPong(String pattern) {
                        // Keepalive
                    }
                };
                this.activePubSub = pubSub;
                jedis.subscribe(pubSub,
                        channelPrefix + "chat",
                        channelPrefix + "pm",
                        channelPrefix + "spy",
                        channelPrefix + "broadcast",
                        channelPrefix + "join",
                        channelPrefix + "quit",
                        channelPrefix + "playerlist",
                        channelPrefix + "sync");
            } catch (Exception e) {
                plugin.getDebugLogger().debug("RedisMessaging", "Subscriber disconnected, reconnecting in 5s...", e);
                if (!running) break;
                try { Thread.sleep(5000); } catch (InterruptedException ignored) { break; }
            } finally {
                this.activePubSub = null;
            }
        }
    }

    @Override
    public void shutdown() {
        running = false;
        if (inboundProcessorTask != null) {
            try {
                inboundProcessorTask.cancel();
            } catch (Exception ignored) {}
            inboundProcessorTask = null;
        }
        JedisPubSub pubSub = this.activePubSub;
        if (pubSub != null && pubSub.isSubscribed()) {
            try {
                pubSub.unsubscribe();
            } catch (Exception ignored) {}
        }
        if (subscriberThread != null) {
            subscriberThread.interrupt();
            try { subscriberThread.join(3000); } catch (InterruptedException ignored) {}
        }
        inboundQueue.clear();
        plugin.getDebugLogger().debug("RedisMessaging", "Redis pub/sub subscriber stopped");
    }

    @Override
    public void publish(String channel, String senderName, String senderUUID, String serverName, String message) {
        JedisPool pool = redisStorage.getJedisPool();
        if (pool == null) return;
        CompletableFuture.runAsync(() -> {
            JedisPool currentPool = redisStorage.getJedisPool();
            if (currentPool == null) return;
            try (Jedis jedis = currentPool.getResource()) {
                String payload = serverName + "|" + senderUUID + "|" + senderName + "|" + message;
                jedis.publish(channelPrefix + channel, payload);
            } catch (Exception e) {
                plugin.getDebugLogger().debug("RedisMessaging", "Failed to publish to " + channel, e);
            }
        });
    }

    @Override
    public void publishSync(String channel, String senderName, String senderUUID, String serverName, String message) {
        JedisPool pool = redisStorage.getJedisPool();
        if (pool == null) return;
        try (Jedis jedis = pool.getResource()) {
            String payload = serverName + "|" + senderUUID + "|" + senderName + "|" + message;
            jedis.publish(channelPrefix + channel, payload);
        } catch (Exception e) {
            plugin.getDebugLogger().debug("RedisMessaging", "Failed to publish (sync) to " + channel, e);
        }
    }

    @Override
    public void onMessage(MessageHandler handler) {
        this.messageHandler = handler;
    }

    @Override
    public boolean isEnabled() {
        return running && redisStorage.getJedisPool() != null;
    }

    public String getServerName() {
        return serverName;
    }
}