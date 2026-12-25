package dev.allofus.fusioncore.tools;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Mods sent by GCK Launcher. They wait in private storage and replace BepInEx/plugins/GCK right before the
 * game starts, when storage access is already granted. Other plugins in the folder are never touched.
 */
public final class ModInbox {
    public static final String TARGET_PACKAGE = "com.innersloth.spacemafia";
    private static final long MAX_UNPACKED = 1024L * 1024 * 1024;

    private ModInbox() {
    }

    public static File waiting(File filesDir) {
        return new File(filesDir, "gck-mods");
    }

    /** Copies one mod into the folder, checking its hash. Zips are unpacked. */
    public static void receive(InputStream in, String name, String sha256, File folder) throws IOException {
        String lower = name.toLowerCase(Locale.ROOT);
        boolean zip = lower.endsWith(".zip");
        if (name.contains("/") || name.contains("\\") || !(zip || lower.endsWith(".dll"))) {
            throw new IOException("Not a mod file: " + name);
        }
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Failed to create " + folder);

        File file = new File(folder, name);
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) {
                digest.update(buffer, 0, count);
                out.write(buffer, 0, count);
            }
        }
        StringBuilder hash = new StringBuilder();
        for (byte b : digest.digest()) hash.append(String.format(Locale.ROOT, "%02x", b));
        if (!hash.toString().equals(sha256)) throw new IOException("SHA-256 mismatch: " + name);

        if (zip) {
            unzip(file, folder);
            if (!file.delete()) throw new IOException("Failed to delete " + file);
        }
    }

    /** Takes BepInEx/plugins when the zip has it, otherwise loose DLLs. The Windows BepInEx is left out. */
    private static void unzip(File file, File folder) throws IOException {
        String root = folder.getCanonicalPath() + File.separator;
        long total = 0;
        int copied = 0;
        try (ZipFile zip = new ZipFile(file)) {
            List<? extends ZipEntry> entries = Collections.list(zip.entries());
            boolean hasPlugins = false;
            for (ZipEntry entry : entries) hasPlugins |= !entry.isDirectory() && pluginPath(entry.getName()) != null;

            for (ZipEntry entry : entries) {
                if (entry.isDirectory()) continue;
                String path = hasPlugins ? pluginPath(entry.getName()) : looseDll(entry.getName());
                if (path == null) continue;

                File target = new File(folder, path);
                if (!target.getCanonicalPath().startsWith(root)) throw new IOException("Blocked zip entry: " + entry.getName());
                if (target.equals(file)) throw new IOException("Blocked zip entry: " + entry.getName());
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Failed to create " + parent);
                try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = in.read(buffer)) > 0) {
                        total += count;
                        if (total > MAX_UNPACKED) throw new IOException("Zip is too large: " + file.getName());
                        out.write(buffer, 0, count);
                    }
                }
                copied++;
            }
        }
        if (copied == 0) throw new IOException("No mod inside " + file.getName());
    }

    private static String pluginPath(String entry) {
        String path = "/" + entry.replace('\\', '/');
        String marker = "/bepinex/plugins/";
        int start = path.toLowerCase(Locale.ROOT).indexOf(marker);
        return start < 0 ? null : path.substring(start + marker.length());
    }

    private static String looseDll(String entry) {
        String path = entry.replace('\\', '/');
        String lower = "/" + path.toLowerCase(Locale.ROOT);
        boolean loader = lower.contains("/bepinex/") || lower.contains("/dotnet/") || lower.endsWith("/winhttp.dll");
        return lower.endsWith(".dll") && !loader ? path : null;
    }

    /** Replaces the plugins of the last launch with the waiting ones. Does nothing when none are waiting. */
    public static void install(File waiting, File plugins) throws IOException {
        if (!waiting.isDirectory()) return;
        File target = new File(plugins, "GCK");
        if (!Utilities.deleteRecursive(target)) throw new IOException("Failed to clear " + target);
        copy(waiting, target);
        Utilities.deleteRecursive(waiting);
    }

    private static void copy(File from, File to) throws IOException {
        File[] children = from.listFiles();
        if (children != null) {
            if (!to.isDirectory() && !to.mkdirs()) throw new IOException("Failed to create " + to);
            for (File child : children) copy(child, new File(to, child.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
        }
    }
}
