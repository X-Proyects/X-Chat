package com.fabian.xchat.bootstrap;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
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
 * Auto-downloader and offline bundled fallback for X-API.
 * Call {@link #ensurePresent(JavaPlugin)} inside {@code onLoad()}.
 *
 * @return {@code true} if X-API is loaded and ready; {@code false} if it was
 *         just downloaded/extracted (or missing) and a server restart is required.
 */
public final class XAPIBootstrapper {

    private static final String JAR_NAME = "X-API.jar";
    private static final String USER_AGENT = "X-Chat-AutoDownloader/3.1 (https://github.com/fabianfamr/X-Chat)";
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

    @SuppressWarnings("deprecation")
    public static boolean ensurePresent(JavaPlugin plugin) {
        Logger log = plugin.getLogger();

        if (Bukkit.getPluginManager().getPlugin("X-API") != null) {
            return true;
        }

        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir == null) {
            pluginsDir = new File("plugins");
        }
        File xapiJar = new File(pluginsDir, JAR_NAME);

        if (xapiJar.exists() && isValidJarFile(xapiJar)) {
            log.warning("X-API.jar found in plugins/ but is not loaded yet. Please restart the server.");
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
            log.warning("A server restart is required to load X-API.");
            Bukkit.broadcast(
                    ChatColor.translateAlternateColorCodes('&',
                            "&8[&b" + plugin.getName() + "&8] &eX-API was downloaded automatically. Please restart the server."),
                    "bukkit.broadcast.admin"
            );
        } else if (extractBundledXAPI(plugin, xapiJar, log)) {
            log.info("Extracted bundled X-API.jar to plugins/" + JAR_NAME + " (offline fallback).");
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

    private static boolean extractBundledXAPI(JavaPlugin plugin, File destination, Logger log) {
        String[] resourcePaths = {"lib/" + JAR_NAME, "libs/" + JAR_NAME, JAR_NAME};
        File parentDir = destination.getParentFile();
        for (String resourcePath : resourcePaths) {
            File tempFile = new File(parentDir != null ? parentDir : new File("."), destination.getName() + ".part");
            try (InputStream in = plugin.getResource(resourcePath)) {
                if (in == null) {
                    continue;
                }
                if (parentDir != null && !parentDir.exists()) {
                    parentDir.mkdirs();
                }
                Files.copy(in, tempFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (!isValidJarFile(tempFile)) {
                    log.warning("Bundled resource " + resourcePath + " is not a valid JAR.");
                    tempFile.delete();
                    continue;
                }
                Files.move(tempFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (Exception e) {
                if (tempFile.exists()) {
                    tempFile.delete();
                }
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
        File parentDir = destination.getParentFile();
        File tempFile = new File(parentDir != null ? parentDir : new File("."), destination.getName() + ".part");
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

            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs();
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
