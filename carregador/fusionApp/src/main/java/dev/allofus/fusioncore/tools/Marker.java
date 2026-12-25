package dev.allofus.fusioncore.tools;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Records what a folder was prepared for, written last so that an interrupted copy is never trusted. */
public final class Marker {
    private static final String NAME = ".gck_ready";

    private Marker() {
    }

    public static boolean matches(File folder, String key) {
        try (InputStream in = new FileInputStream(new File(folder, NAME))) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = in.read(buffer)) > 0) text.write(buffer, 0, count);
            return key.equals(new String(text.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    public static void write(File folder, String key) throws IOException {
        try (OutputStream out = new FileOutputStream(new File(folder, NAME))) {
            out.write(key.getBytes(StandardCharsets.UTF_8));
        }
    }
}
