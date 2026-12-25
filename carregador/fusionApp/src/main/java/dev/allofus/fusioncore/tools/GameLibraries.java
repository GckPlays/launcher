package dev.allofus.fusioncore.tools;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Finds the game's native libraries. Android leaves them inside the APK when it installs without extracting them. */
public final class GameLibraries {
    private static final String ABI = "arm64-v8a";
    private static final String MAIN = "libil2cpp.so";

    private GameLibraries() {
    }

    public static File locate(File installed, List<String> apks, File cache) throws IOException {
        if (installed != null && new File(installed, MAIN).isFile()) return installed;

        File folder = new File(cache, ABI);
        // Android gives the APK a new path on every update.
        String key = String.join("\n", apks);
        if (Marker.matches(folder, key)) return folder;
        if (!Utilities.deleteRecursive(folder) || !folder.mkdirs()) throw new IOException("Failed to prepare " + folder);

        String prefix = "lib/" + ABI + "/";
        for (String apk : apks) {
            try (ZipFile zip = new ZipFile(apk)) {
                for (ZipEntry entry : Collections.list(zip.entries())) {
                    String name = entry.getName();
                    if (!name.startsWith(prefix) || !name.endsWith(".so") || name.indexOf('/', prefix.length()) >= 0) continue;
                    try (InputStream in = zip.getInputStream(entry);
                         OutputStream out = new FileOutputStream(new File(folder, name.substring(prefix.length())))) {
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
                    }
                }
            }
        }
        if (!new File(folder, MAIN).isFile()) throw new IOException("The installed game has no " + ABI + " libraries");
        Marker.write(folder, key);
        return folder;
    }
}
