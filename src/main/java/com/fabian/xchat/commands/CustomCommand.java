package com.fabian.xchat.commands;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xchat.XChat;
import com.fabian.xchat.storage.StorageProvider;
import com.fabian.xchat.storage.YamlStorageProvider;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

public class CustomCommand extends Command {

    private static final Pattern DANGEROUS_TAG_PATTERN = Pattern.compile("<[/]?(?i)(click|hover|insert|font)[^>]*>");

    private final XChat plugin;
    private final String type; // "clear", "msg", "reply", "spy", "ignore", "sudo", "chatlog", "broadcast"

    public CustomCommand(XChat plugin, String name, String type, List<String> aliases, String permission) {
        super(name);
        this.plugin = plugin;
        this.type = type;
        this.setAliases(aliases);
        this.setPermission(permission);
    }

    @Override
    public boolean execute(@NotNull CommandSender sender, @NotNull String label, @NotNull String[] args) {
        plugin.getDebugLogger().debug("CustomCommand", "Dynamic command executed: /" + label + " (type: " + type + ") by " + sender.getName());
        String perm = getPermission();
        if (perm != null && !perm.isEmpty() && !sender.hasPermission(perm)) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("no-permission")));
            return true;
        }

        switch (type) {
            case "clear":
                handleClear(sender);
                break;
            case "msg":
                handleMsg(sender, args);
                break;
            case "reply":
                handleReply(sender, args);
                break;
            case "spy":
                handleSpy(sender);
                break;
            case "ignore":
                handleIgnore(sender, args);
                break;
            case "sudo":
                handleSudo(sender, args);
                break;
            case "chatlog":
                handleChatLog(sender, args);
                break;
            case "broadcast":
                handleBroadcast(sender, args);
                break;
        }
        return true;
    }

    private void handleClear(CommandSender sender) {
        String blanks = String.join("\n", Collections.nCopies(100, ""));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(blanks);
        }
        String msg = plugin.getLanguageManager().getMessage("chat-cleared").replace("%player%", sender.getName());
        ColorUtils.broadcastLegacy(null, msg);
    }

    private String sanitizePmContent(CommandSender sender, String message) {
        String allColorsPerm = plugin.getConfig().getString("general-permissions.all-colors", "xchat.colors");
        if (!(sender instanceof Player) || sender.hasPermission(allColorsPerm)) {
            return DANGEROUS_TAG_PATTERN.matcher(message).replaceAll("");
        }
        return MiniMessage.miniMessage().escapeTags(message);
    }

    private void handleMsg(CommandSender sender, String[] args) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        if (args.length < 2) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("define-msg-target").replace("%command%", getName())));
            return;
        }

        CommandSender target;
        UUID targetUUID;

        if (args[0].equalsIgnoreCase("console")) {
            target = Bukkit.getConsoleSender();
            targetUUID = new UUID(0, 0);
        } else {
            target = Bukkit.getPlayer(args[0]);
            if (target == null || (target instanceof Player && !((Player) target).isOnline())) {
                if (plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()
                        && plugin.isCrossServerPlayerOnline(args[0])) {
                    sendCrossServerPM(sender, plugin.getCrossServerPlayerCanonicalName(args[0]), args);
                    return;
                }
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-not-found")));
                return;
            }
            targetUUID = ((Player) target).getUniqueId();
        }

        if (pSender != null) {
            if (target.equals(pSender)) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-cannot-msg-self")));
                return;
            }

            if (target instanceof Player && plugin.isIgnoring(targetUUID, pSender.getUniqueId())) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignoring-you")));
                return;
            }

            if (target instanceof Player && plugin.isIgnoring(pSender.getUniqueId(), targetUUID)) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignored").replace("%player%", target.getName())));
                return;
            }
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            sb.append(args[i]).append(" ");
        }
        String message = sanitizePmContent(sender, sb.toString().trim());

        sendPrivateMessage(sender, target, targetUUID, message);
    }

    private void handleReply(CommandSender sender, String[] args) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        if (args.length < 1) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("define-message").replace("%command%", getName())));
            return;
        }

        UUID senderUUID = pSender != null ? pSender.getUniqueId() : new UUID(0, 0);
        UUID targetUUID = plugin.getLastMessageTarget(senderUUID);

        String crossServerTargetName = null;
        if (targetUUID == null) {
            crossServerTargetName = plugin.getCrossServerReplyName(senderUUID);
        }

        if (targetUUID == null && crossServerTargetName == null) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("no-reply-target")));
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (String arg : args) {
            sb.append(arg).append(" ");
        }
        String message = sanitizePmContent(sender, sb.toString().trim());

        if (targetUUID == null) {
            Player localTarget = Bukkit.getPlayerExact(crossServerTargetName);
            if (localTarget != null && localTarget.isOnline()) {
                if (pSender != null && plugin.isIgnoring(localTarget.getUniqueId(), senderUUID)) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignoring-you")));
                    return;
                }
                if (pSender != null && plugin.isIgnoring(senderUUID, localTarget.getUniqueId())) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignored").replace("%player%", localTarget.getName())));
                    return;
                }
                sendPrivateMessage(sender, localTarget, localTarget.getUniqueId(), message);
                return;
            }

            if (plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()
                    && plugin.isCrossServerPlayerOnline(crossServerTargetName)) {
                dispatchCrossServerPM(sender, plugin.getCrossServerPlayerCanonicalName(crossServerTargetName), message);
                return;
            }
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-not-found")));
            return;
        }

        CommandSender target;
        if (targetUUID.equals(new UUID(0, 0))) {
            target = Bukkit.getConsoleSender();
        } else {
            target = Bukkit.getPlayer(targetUUID);
            if (target == null || (target instanceof Player && !((Player) target).isOnline())) {
                String remoteName = plugin.getCrossServerPlayerName(targetUUID);
                if (remoteName != null && plugin.getMessagingService() != null
                        && plugin.getMessagingService().isEnabled()
                        && plugin.isCrossServerPlayerOnline(remoteName)) {
                    if (pSender != null && plugin.isIgnoring(targetUUID, senderUUID)) {
                        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignoring-you")));
                        return;
                    }
                    if (pSender != null && plugin.isIgnoring(senderUUID, targetUUID)) {
                        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignored").replace("%player%", remoteName)));
                        return;
                    }
                    dispatchCrossServerPM(sender, remoteName, message);
                    return;
                }
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-not-found")));
                return;
            }
        }

        if (pSender != null && target instanceof Player) {
            if (plugin.isIgnoring(targetUUID, senderUUID)) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignoring-you")));
                return;
            }
            if (plugin.isIgnoring(senderUUID, targetUUID)) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-ignored").replace("%player%", target.getName())));
                return;
            }
        }

        sendPrivateMessage(sender, target, targetUUID, message);
    }

    private void sendPrivateMessage(CommandSender sender, CommandSender target, UUID targetUUID, String message) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        String senderName = pSender != null ? sender.getName() : plugin.getLanguageManager().getMessage("console-name");
        String targetName = target instanceof Player ? target.getName() : plugin.getLanguageManager().getMessage("console-name");

        String senderMsg = plugin.getLanguageManager().getMessage("msg-format-sender")
                .replace("%target%", targetName)
                .replace("%message%", message);
        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, senderMsg));

        String receiverMsg = plugin.getLanguageManager().getMessage("msg-format-receiver")
                .replace("%sender%", senderName)
                .replace("%message%", message);
        ColorUtils.sendComponent(target, ColorUtils.format(target instanceof Player ? (Player) target : null, receiverMsg));

        UUID senderUUID = pSender != null ? pSender.getUniqueId() : new UUID(0, 0);
        UUID effectiveTargetUUID = targetUUID != null ? targetUUID : (target instanceof Player ? ((Player) target).getUniqueId() : new UUID(0, 0));

        plugin.setLastMessageTarget(senderUUID, effectiveTargetUUID);
        plugin.setLastMessageTarget(effectiveTargetUUID, senderUUID);
        StorageProvider sp = plugin.getStorageProvider();
        if (sp != null && !(sp instanceof YamlStorageProvider)) {
            SchedulerUtil.runAsync(plugin, () -> {
                sp.setLastMessageTarget(senderUUID, effectiveTargetUUID);
                sp.setLastMessageTarget(effectiveTargetUUID, senderUUID);
            });
            plugin.publishSyncState("reply", senderUUID + "|" + effectiveTargetUUID);
            plugin.publishSyncState("reply", effectiveTargetUUID + "|" + senderUUID);
        }

        String spyMsg = plugin.getLanguageManager().getMessage("social-spy-format")
                .replace("%sender%", senderName)
                .replace("%target%", target.getName())
                .replace("%message%", MiniMessage.miniMessage().escapeTags(message));
        String spyLegacy = ColorUtils.toLegacyString(ColorUtils.format(null, spyMsg));

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("xchat.command.spy") && plugin.isSpyEnabled(online.getUniqueId())
                    && !online.equals(sender) && !online.equals(target)) {
                online.sendMessage(spyLegacy);
            }
        }

        if (plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()) {
            String senderUuidStr = pSender != null ? pSender.getUniqueId().toString() : "00000000-0000-0000-0000-000000000000";
            plugin.getMessagingService().publish("spy", senderName, senderUuidStr,
                    plugin.getServerName(), spyLegacy);
        }
    }

    private void sendCrossServerPM(CommandSender sender, String targetName, String[] args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            sb.append(args[i]).append(" ");
        }
        String message = sanitizePmContent(sender, sb.toString().trim());
        dispatchCrossServerPM(sender, targetName, message);
    }

    private void dispatchCrossServerPM(CommandSender sender, String targetName, String message) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        if (plugin.getMessagingService() == null || !plugin.getMessagingService().isEnabled() || targetName == null) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender,
                    plugin.getLanguageManager().getMessage("player-not-found")));
            return;
        }

        if (pSender != null && targetName.equalsIgnoreCase(pSender.getName())) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender,
                    plugin.getLanguageManager().getMessage("player-cannot-msg-self")));
            return;
        }

        UUID targetUUID = plugin.getCrossServerPlayerUUID(targetName);
        if (pSender != null && targetUUID != null) {
            if (plugin.isIgnoring(pSender.getUniqueId(), targetUUID)) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender,
                        plugin.getLanguageManager().getMessage("player-ignored").replace("%player%", targetName)));
                return;
            }
            if (plugin.isIgnoring(targetUUID, pSender.getUniqueId())) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender,
                        plugin.getLanguageManager().getMessage("player-ignoring-you")));
                return;
            }
        }

        String senderName = pSender != null ? sender.getName() : plugin.getLanguageManager().getMessage("console-name");
        String senderUUID = pSender != null ? pSender.getUniqueId().toString() : "00000000-0000-0000-0000-000000000000";

        String payload = targetName + "|" + senderName + "|" + message;
        plugin.getMessagingService().publish("pm", senderName, senderUUID, plugin.getServerName(), payload);

        String senderMsg = plugin.getLanguageManager().getMessage("msg-format-sender")
                .replace("%target%", targetName)
                .replace("%message%", message);
        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, senderMsg));

        if (pSender != null) {
            UUID senderUuid = pSender.getUniqueId();
            if (targetUUID != null) {
                plugin.setLastMessageTarget(senderUuid, targetUUID);
            } else {
                plugin.getLastMessageTargetMap().remove(senderUuid);
            }
            plugin.setCrossServerReplyName(senderUuid, targetName);
        }

        String spyMsg = plugin.getLanguageManager().getMessage("social-spy-format")
                .replace("%sender%", senderName)
                .replace("%target%", targetName)
                .replace("%message%", MiniMessage.miniMessage().escapeTags(message));
        String spyLegacy = ColorUtils.toLegacyString(ColorUtils.format(null, spyMsg));
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("xchat.command.spy") && plugin.isSpyEnabled(online.getUniqueId()) && !online.equals(sender)) {
                online.sendMessage(spyLegacy);
            }
        }

        plugin.getMessagingService().publish("spy", senderName, senderUUID, plugin.getServerName(), spyLegacy);
    }

    private void handleSpy(CommandSender sender) {
        if (!(sender instanceof Player)) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("only-players-spy")));
            return;
        }
        Player player = (Player) sender;
        UUID uuid = player.getUniqueId();

        boolean isSpy = plugin.toggleSpy(uuid);
        StorageProvider sp = plugin.getStorageProvider();
        if (sp != null && !(sp instanceof YamlStorageProvider)) {
            SchedulerUtil.runAsync(plugin, () -> sp.setSpyEnabled(uuid, isSpy));
            plugin.publishSyncState("spy", uuid + "|" + (isSpy ? "1" : "0"));
        }
        String msgKey = isSpy ? "social-spy-toggled-on" : "social-spy-toggled-off";
        ColorUtils.sendComponent(sender, ColorUtils.format(player, plugin.getLanguageManager().getMessage(msgKey)));
    }

    private void handleIgnore(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("only-players-ignore")));
            return;
        }
        Player pSender = (Player) sender;

        if (args.length < 1) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("define-player").replace("%command%", getName())));
            return;
        }

        ResolvedPlayer resolved = resolveKnownPlayer(args[0]);
        if (resolved == null) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-not-found")));
            return;
        }

        if (resolved.uuid.equals(pSender.getUniqueId())) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("cannot-ignore-self")));
            return;
        }

        boolean ignored = plugin.toggleIgnore(pSender.getUniqueId(), resolved.uuid);
        if (plugin.getStorageProvider() != null && !(plugin.getStorageProvider() instanceof YamlStorageProvider)) {
            plugin.publishSyncState("ignore", pSender.getUniqueId() + "|" + resolved.uuid + "|" + (ignored ? "1" : "0"));
        }

        String msgKey = ignored ? "player-ignored" : "player-unignored";
        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage(msgKey).replace("%player%", resolved.name)));
    }

    private void handleSudo(CommandSender sender, String[] args) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        if (args.length < 2) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("define-player-action").replace("%command%", getName())));
            return;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null || !target.isOnline()) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("player-not-found")));
            return;
        }

        if (target.hasPermission("xchat.exempt.sudo") && !sender.hasPermission("xchat.bypass.exempt")) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("sudo-exempt")));
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            sb.append(args[i]).append(" ");
        }
        String action = sb.toString().trim();

        SchedulerUtil.runForPlayer(plugin, target, () -> {
            if (!target.isOnline()) return;
            if (action.startsWith("/")) {
                target.performCommand(action.substring(1));
            } else {
                target.chat(action);
            }
        });

        ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("sudo-success")
                .replace("%player%", target.getName())
                .replace("%action%", action)));
    }

    private void handleChatLog(CommandSender sender, String[] args) {
        Player pSender = sender instanceof Player ? (Player) sender : null;
        if (args.length < 1) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("define-player-page").replace("%command%", getName())));
            return;
        }

        ResolvedPlayer resolved = resolveKnownPlayer(args[0]);
        if (resolved == null) {
            ColorUtils.sendComponent(sender, ColorUtils.format(pSender, plugin.getLanguageManager().getMessage("player-not-found")));
            return;
        }

        int requestedPage = 1;
        if (args.length > 1) {
            try { requestedPage = Integer.parseInt(args[1]); } catch (NumberFormatException ignored) {}
        }
        final int pageArg = requestedPage;

        plugin.getChatHistoryManager().loadPlayerAsync(resolved.uuid, history -> {
            if (pSender != null && !pSender.isOnline()) return;

            if (history.isEmpty()) {
                ColorUtils.sendComponent(sender, ColorUtils.format(pSender,
                        plugin.getLanguageManager().getMessage("no-recent-history").replace("%player%", resolved.name)));
                return;
            }

            int perPage = 15;
            int maxPages = (int) Math.ceil(history.size() / (double) perPage);
            int page = Math.max(1, Math.min(pageArg, maxPages));

            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("chatlog-header")
                    .replace("%player%", resolved.name)
                    .replace("%page%", String.valueOf(page))
                    .replace("%max%", String.valueOf(maxPages))));

            int start = (page - 1) * perPage;
            int end = Math.min(start + perPage, history.size());

            for (int i = start; i < end; i++) {
                ColorUtils.sendComponent(sender, Component.text(history.get(i)));
            }
        });
    }

    private void handleBroadcast(CommandSender sender, String[] args) {
        if (args.length == 0) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("broadcast-usage").replace("%command%", this.getName())));
            return;
        }

        String message = String.join(" ", args);
        List<String> formattedLines = new ArrayList<>();

        Object formatObj = plugin.getConfig().get("broadcast-settings.format");
        if (formatObj instanceof List) {
            List<?> list = (List<?>) formatObj;
            for (Object line : list) {
                if (line != null) {
                    formattedLines.add(line.toString().replace("{message}", message));
                }
            }
        } else if (formatObj != null) {
            formattedLines.add(formatObj.toString().replace("{message}", message));
        } else {
            formattedLines.add(plugin.getLanguageManager().getMessage("broadcast-fallback").replace("{message}", message));
        }

        StringBuilder legacyLines = new StringBuilder();
        StringBuilder jsonLines = new StringBuilder();

        for (String formattedLine : formattedLines) {
            Component comp = ColorUtils.format(null, formattedLine);
            for (Player p : Bukkit.getOnlinePlayers()) {
                ColorUtils.sendComponent(p, comp);
            }
            String legacyLine = ColorUtils.toLegacyString(comp);
            Bukkit.getConsoleSender().sendMessage(org.bukkit.ChatColor.stripColor(legacyLine));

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

        boolean crossServer = plugin.getConfig().getBoolean("broadcast-settings.cross-server", true);
        boolean showServerPrefix = plugin.getConfig().getBoolean("broadcast-settings.show-server-prefix", true);
        if (crossServer && plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()) {
            String senderName = sender instanceof Player ? sender.getName() : "Console";
            String senderUUID = sender instanceof Player ? ((Player) sender).getUniqueId().toString() : "00000000-0000-0000-0000-000000000000";
            String payload = "J\n" + (showServerPrefix ? "1" : "0") + "\n" + formattedLines.size() + "\n" + legacyLines + "\n" + jsonLines;
            plugin.getMessagingService().publish("broadcast", senderName, senderUUID,
                    plugin.getServerName(), payload);
        }
    }

    /**
     * Resolves a player by name without performing blocking Mojang HTTP requests:
     * 1) local online player, 2) cross-server player cache, 3) cached offline players on disk.
     */
    private ResolvedPlayer resolveKnownPlayer(String name) {
        if (name == null || name.isEmpty()) return null;

        Player online = Bukkit.getPlayer(name);
        if (online != null) {
            return new ResolvedPlayer(online.getUniqueId(), online.getName());
        }

        UUID crossUuid = plugin.getCrossServerPlayerUUID(name);
        if (crossUuid != null) {
            String canonical = plugin.getCrossServerPlayerCanonicalName(name);
            return new ResolvedPlayer(crossUuid, canonical != null ? canonical : name);
        }

        for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
            String offName = offline.getName();
            if (offName != null && offName.equalsIgnoreCase(name)) {
                return new ResolvedPlayer(offline.getUniqueId(), offName);
            }
        }
        return null;
    }

    private static class ResolvedPlayer {
        final UUID uuid;
        final String name;

        ResolvedPlayer(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    @Override
    public @NotNull List<String> tabComplete(@NotNull CommandSender sender, @NotNull String alias, @NotNull String[] args) throws IllegalArgumentException {
        List<String> completions = new ArrayList<>();
        if ("msg".equalsIgnoreCase(type) || "ignore".equalsIgnoreCase(type) || "sudo".equalsIgnoreCase(type) || "chatlog".equalsIgnoreCase(type)) {
            if (args.length == 1) {
                String search = args[0].toLowerCase();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!p.equals(sender) && p.getName().toLowerCase().startsWith(search)) {
                        completions.add(p.getName());
                    }
                }
                if (!"sudo".equalsIgnoreCase(type)) {
                    long now = System.currentTimeMillis();
                    for (Map.Entry<String, Long> entry : plugin.getCrossServerPlayers().entrySet()) {
                        if (now - entry.getValue() > 90000L) continue;
                        String name = entry.getKey();
                        if (!sender.getName().equalsIgnoreCase(name) && name.toLowerCase().startsWith(search) && !completions.contains(name)) {
                            completions.add(name);
                        }
                    }
                }
            }
        }
        return completions;
    }
}