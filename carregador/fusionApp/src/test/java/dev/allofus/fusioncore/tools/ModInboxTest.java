package dev.allofus.fusioncore.tools;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ModInboxTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static String hash(byte[] data) throws Exception {
        StringBuilder text = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) text.append(String.format("%02x", b));
        return text.toString();
    }

    private static byte[] zip(String... names) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (String name : names) {
                out.putNextEntry(new ZipEntry(name));
                out.write(name.getBytes());
            }
        }
        return bytes.toByteArray();
    }

    private void receive(byte[] data, String name, File folder) throws Exception {
        ModInbox.receive(new ByteArrayInputStream(data), name, hash(data), folder);
    }

    @Test public void replacesOnlyItsOwnFolder() throws Exception {
        File waiting = new File(temp.getRoot(), "waiting"), plugins = temp.newFolder("plugins");
        Files.write(new File(plugins, "Other.dll").toPath(), new byte[]{1});
        File old = new File(plugins, "GCK/0");
        assertTrue(old.mkdirs());
        Files.write(new File(old, "Old.dll").toPath(), new byte[]{2});
        receive(new byte[]{3, 4}, "Mod.dll", new File(waiting, "0"));

        ModInbox.install(waiting, plugins);

        assertArrayEquals(new byte[]{3, 4}, Files.readAllBytes(new File(plugins, "GCK/0/Mod.dll").toPath()));
        assertFalse(new File(old, "Old.dll").exists());
        assertTrue(new File(plugins, "Other.dll").exists());
        assertFalse(waiting.exists());
        ModInbox.install(waiting, plugins);
        assertTrue(new File(plugins, "GCK/0/Mod.dll").exists());
    }

    @Test public void takesOnlyPluginsFromAZipWithBepInEx() throws Exception {
        File folder = new File(temp.getRoot(), "0");
        receive(zip("Pack/BepInEx/core/BepInEx.Core.dll", "winhttp.dll", "Pack/BepInEx/plugins/sub/Mod.dll", "Pack\\BepInEx\\plugins\\data.json"), "mod.zip", folder);
        assertTrue(new File(folder, "sub/Mod.dll").exists());
        assertTrue(new File(folder, "data.json").exists());
        assertFalse(new File(folder, "Pack").exists());
        assertFalse(new File(folder, "winhttp.dll").exists());
        assertFalse(new File(folder, "mod.zip").exists());
    }

    @Test public void takesLooseDlls() throws Exception {
        File folder = new File(temp.getRoot(), "0");
        receive(zip("Mod.dll", "winhttp.dll", "leia.txt"), "mod.zip", folder);
        assertArrayEquals(new String[]{"Mod.dll"}, folder.list());
    }

    @Test public void refusesBadFiles() throws Exception {
        File folder = new File(temp.getRoot(), "a/0");
        assertThrows(IOException.class, () -> ModInbox.receive(new ByteArrayInputStream(new byte[]{1}), "Mod.dll", hash(new byte[]{2}), folder));
        assertThrows(IOException.class, () -> receive(new byte[]{1}, "../Mod.dll", folder));
        assertThrows(IOException.class, () -> receive(new byte[]{1}, "Mod.exe", folder));
        assertThrows(IOException.class, () -> receive(zip("BepInEx/plugins/../../evil.dll"), "mod.zip", folder));
        assertThrows(IOException.class, () -> receive(zip("leia.txt"), "mod.zip", folder));
        assertFalse(new File(temp.getRoot(), "evil.dll").exists());
    }
}
