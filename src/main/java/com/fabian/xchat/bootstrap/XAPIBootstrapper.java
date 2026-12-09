package com.fabian.xchat.bootstrap;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto-downloader and dynamic hot-loader for X-API.
 * Call {@link #ensurePresent(JavaPlugin)} inside {@code onLoad()}, and optionally
 * {@link #ensurePresentOnEnable(JavaPlugin)} inside {@code onEnable()} if {@code onLoad()} returned {@code false}.
 */
public final class XAPIBootstrapper {

    private static final String JAR_NAME = "X-API.jar";
    private static final String USER_AGENT = "X-Chat-AutoDownloader/1.5 (https://github.com/X-Proyects/X-Chat)";
    private static final String[] MODRINTH_SLUGS = {"x-api", "xapi"};
    private static final String MODRINTH_VERSION_TEMPLATE =
            "https://api.modrinth.com/v2/project/%s/version?limit=1";
    private static final String GITHUB_LATEST_RELEASE_API =
            "https://api.github.com/repos/X-Proyects/X-API/releases/latest";
    private static final String SPIGET_DOWNLOAD_URL =
            "https://api.spiget.org/v2/resources/140963/download";

    private static final Pattern MODRINTH_URL_PATTERN =
            Pattern.compile("\"url\"\\s*:\\s*\"(https://cdn\\.modrinth\\.com/[^\"]+\\.jar)\"");
    private static final Pattern GITHUB_JAR_PATTERN =
            Pattern.compile("\"browser_download_url\"\\s*:\\s*\"(https://[^\"]+\\.jar)\"");

    private XAPIBootstrapper() {
    }

    /**
     * Ensures X-API is installed, loaded, and visible to {@code plugin}'s classloader.
     *
     * @return {@code true} if X-API is loaded and accessible; {@code false} if a server restart is required.
     */
    public static boolean ensurePresent(JavaPlugin plugin) {
        return ensurePresent(plugin, false);
    }

    /**
     * Retry entry point intended for {@code onEnable()} when {@code onLoad()} returned {@code false}.
     * If X-API is already loaded but not yet enabled (e.g. deferred from {@code onLoad()} on Folia/Paper),
     * attempts to enable it and link its classloader.
     */
    public static boolean ensurePresentOnEnable(JavaPlugin plugin) {
        return ensurePresent(plugin, true);
    }

    @SuppressWarnings("deprecation")
    private static boolean ensurePresent(JavaPlugin plugin, boolean allowEnableExisting) {
        Logger log = plugin.getLogger();

        Plugin existing = Bukkit.getPluginManager().getPlugin("X-API");
        if (existing != null) {
            if (allowEnableExisting && !existing.isEnabled()) {
                try {
                    Bukkit.getPluginManager().enablePlugin(existing);
                } catch (Throwable t) {
                    log.warning("Could not enable X-API dynamically: " + t.getMessage());
                    return false;
                }
            }
            return ensureClassLoaderAccess(plugin, existing, log);
        }

        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir == null) {
            pluginsDir = new File("plugins");
        }
        File xapiJar = new File(pluginsDir, JAR_NAME);

        if (xapiJar.exists() && isValidJarFile(xapiJar)) {
            if (!allowEnableExisting) {
                log.info("X-API.jar found in plugins/ but not loaded yet. Attempting dynamic load...");
            }
            if (loadAndEnable(plugin, xapiJar, log)) {
                return true;
            }
            log.warning("X-API.jar could not be loaded dynamically. Please restart the server.");
            return false;
        }
        if (xapiJar.exists()) {
            log.warning("Existing plugins/" + JAR_NAME + " appears invalid/corrupted. Replacing it...");
            xapiJar.delete();
        }

        log.info("X-API not found. Attempting automatic download...");
        boolean downloaded = downloadXAPI(xapiJar, log);

        if (downloaded) {
            log.info("X-API downloaded successfully to plugins/" + JAR_NAME);
            if (loadAndEnable(plugin, xapiJar, log)) {
                return true;
            }
            log.warning("A server restart is required to load X-API.");
            Bukkit.broadcast(
                    ChatColor.translateAlternateColorCodes('&',
                            "&8[&b" + plugin.getName() + "&8] &eX-API was downloaded automatically. Please restart the server."),
                    "bukkit.broadcast.admin"
            );
        } else if (extractBundledXAPI(plugin, xapiJar, log)) {
            log.info("Extracted bundled X-API.jar to plugins/" + JAR_NAME + " (offline fallback).");
            if (loadAndEnable(plugin, xapiJar, log)) {
                return true;
            }
            log.warning("A server restart is required to load X-API.");
            Bukkit.broadcast(
                    ChatColor.translateAlternateColorCodes('&',
                            "&8[&b" + plugin.getName() + "&8] &eBundled X-API was extracted automatically. Please restart the server."),
                    "bukkit.broadcast.admin"
            );
        } else {
            log.severe("Could not auto-download or extract X-API. Please install it manually in plugins/");
            log.severe("Download X-API from Modrinth (https://modrinth.com/plugin/x-api) or SpigotMC (https://www.spigotmc.org/resources/140963/).");
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private static boolean loadAndEnable(JavaPlugin caller, File jarFile, Logger log) {
        try {
            PluginManager pm = Bukkit.getPluginManager();
            Plugin loadedPlugin = pm.getPlugin("X-API");
            if (loadedPlugin == null) {
                loadedPlugin = pm.loadPlugin(jarFile);
                if (loadedPlugin == null) {
                    return false;
                }
                loadedPlugin.onLoad();
            }

            if (!loadedPlugin.isEnabled()) {
                pm.enablePlugin(loadedPlugin);
            }

            if (!loadedPlugin.isEnabled()) {
                log.warning("X-API could not be enabled dynamically.");
                return false;
            }

            if (!ensureClassLoaderAccess(caller, loadedPlugin, log)) {
                log.warning("X-API was enabled, but " + caller.getName()
                        + "'s classloader could not be linked dynamically. A server restart is required.");
                return false;
            }

            log.info("X-API v" + loadedPlugin.getDescription().getVersion() + " loaded and enabled dynamically! No restart required.");
            return true;
        } catch (Throwable t) {
            log.warning("Could not dynamically load X-API: " + t.getMessage());
            return false;
        }
    }

    private static boolean ensureClassLoaderAccess(JavaPlugin plugin, Plugin xapiPlugin, Logger log) {
        if (canLoadXAPI(plugin)) {
            return true;
        }

        try {
            ClassLoader callerLoader = plugin.getClass().getClassLoader();
            ClassLoader xapiLoader = xapiPlugin.getClass().getClassLoader();

            // Paper 1.19.3+: ConfiguredPluginClassLoader#getGroup() -> PluginClassLoaderGroup#add(ConfiguredPluginClassLoader)
            Method getGroupMethod = callerLoader.getClass().getMethod("getGroup");
            Object callerGroup = getGroupMethod.invoke(callerLoader);
            if (callerGroup != null) {
                Class<?> configuredLoaderClass = findInterface(
                        callerLoader.getClass(),
                        "io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader"
                );
                Class<?> groupClass = findInterface(
                        callerGroup.getClass(),
                        "io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup"
                );
                if (configuredLoaderClass != null && groupClass != null && configuredLoaderClass.isInstance(xapiLoader)) {
                    Method addMethod = groupClass.getMethod("add", configuredLoaderClass);
                    addMethod.invoke(callerGroup, xapiLoader);
                }
            }
        } catch (Throwable t) {
            log.warning("Could not link X-API into " + plugin.getName() + "'s classloader group: " + t.getMessage());
        }

        if (canLoadXAPI(plugin)) {
            log.info("Linked X-API dynamically into " + plugin.getName() + "'s classloader.");
            return true;
        }
        return false;
    }

    private static boolean canLoadXAPI(JavaPlugin plugin) {
        try {
            Class.forName("com.fabian.xapi.XAPI", false, plugin.getClass().getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static Class<?> findInterface(Class<?> startClass, String interfaceName) {
        for (Class<?> c = startClass; c != null; c = c.getSuperclass()) {
            for (Class<?> iface : c.getInterfaces()) {
                if (interfaceName.equals(iface.getName())) {
                    return iface;
                }
            }
        }
        try {
            return Class.forName(interfaceName, false, startClass.getClassLoader());
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static boolean extractBundledXAPI(JavaPlugin plugin, File destination, Logger log) {
        String[] resourcePaths = {"libs/" + JAR_NAME, "lib/" + JAR_NAME, JAR_NAME};
        for (String resourcePath : resourcePaths) {
            try (InputStream in = plugin.getResource(resourcePath)) {
                if (in == null) {
                    continue;
                }
                if (destination.getParentFile() != null && !destination.getParentFile().exists()) {
                    destination.getParentFile().mkdirs();
                }
                File tempFile = new File(destination.getParentFile(), destination.getName() + ".part");
                Files.copy(in, tempFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (!isValidJarFile(tempFile)) {
                    log.warning("Bundled resource " + resourcePath + " is not a valid JAR.");
                    tempFile.delete();
                    continue;
                }
                Files.move(tempFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (Exception e) {
                log.warning("Failed to extract bundled " + resourcePath + ": " + e.getMessage());
            }
        }
        return false;
    }

    private static boolean downloadXAPI(File destination, Logger log) {
        // 1. Modrinth (tries both x-api and xapi slugs)
        for (String slug : MODRINTH_SLUGS) {
            String modrinthUrl = resolveModrinthUrl(slug, log);
            if (modrinthUrl != null && downloadFrom(modrinthUrl, destination, log)) {
                return true;
            }
        }

        // 2. GitHub Releases fallback
        String githubUrl = resolveGitHubReleaseUrl(log);
        if (githubUrl != null && downloadFrom(githubUrl, destination, log)) {
            return true;
        }

        // 3. Spiget fallback (note: returns HTTP 403 if Spigot resource uses external download URL)
        return downloadFrom(SPIGET_DOWNLOAD_URL, destination, log);
    }

    private static boolean downloadFrom(String urlStr, File destination, Logger log) {
        return downloadFrom(urlStr, destination, log, 0);
    }

    private static boolean downloadFrom(String urlStr, File destination, Logger log, int redirectDepth) {
        if (redirectDepth > 5) {
            log.warning("Too many redirects from " + urlStr);
            return false;
        }

        HttpURLConnection conn = null;
        File tempFile = new File(destination.getParentFile(), destination.getName() + ".part");
        try {
            URL url = URI.create(urlStr).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);

            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == 307 || status == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location != null && !location.isEmpty()) {
                    return downloadFrom(location, destination, log, redirectDepth + 1);
                }
                return false;
            }

            if (status != HttpURLConnection.HTTP_OK) {
                log.warning("HTTP " + status + " from " + urlStr);
                return false;
            }

            if (destination.getParentFile() != null && !destination.getParentFile().exists()) {
                destination.getParentFile().mkdirs();
            }

            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, tempFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }

            if (!isValidJarFile(tempFile)) {
                log.warning("Downloaded file from " + urlStr + " is not a valid JAR (" + tempFile.length() + " bytes).");
                tempFile.delete();
                return false;
            }

            Files.move(tempFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            log.warning("Download failed from " + urlStr + ": " + e.getMessage());
            if (tempFile.exists()) {
                tempFile.delete();
            }
            return false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static boolean isValidJarFile(File file) {
        if (!file.exists() || file.length() < 1024) {
            return false;
        }
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] header = new byte[2];
            if (in.read(header) < 2) {
                return false;
            }
            // ZIP/JAR magic bytes 'PK'
            return header[0] == 0x50 && header[1] == 0x4B;
        } catch (IOException e) {
            return false;
        }
    }

    private static String resolveModrinthUrl(String slug, Logger log) {
        String apiUrl = String.format(MODRINTH_VERSION_TEMPLATE, slug);
        String json = fetchJson(apiUrl, log);
        if (json == null) {
            return null;
        }

        Matcher matcher = MODRINTH_URL_PATTERN.matcher(json);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private static String resolveGitHubReleaseUrl(Logger log) {
        String json = fetchJson(GITHUB_LATEST_RELEASE_API, log);
        if (json == null) {
            return null;
        }

        Matcher matcher = GITHUB_JAR_PATTERN.matcher(json);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private static String fetchJson(String apiUrl, Logger log) {
        HttpURLConnection conn = null;
        try {
            URL url = URI.create(apiUrl).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            log.warning("Lookup failed for " + apiUrl + ": " + e.getMessage());
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
