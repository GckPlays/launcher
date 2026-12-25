package dev.allofus.fusioncore.tools;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class GameLibrariesTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private String apk(String name, String... entries) throws IOException {
        File file = new File(temp.getRoot(), name);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (String entry : entries) {
                out.putNextEntry(new ZipEntry(entry));
                out.write((name + entry).getBytes());
            }
        }
        return file.getPath();
    }

    @Test public void usesTheInstalledFolderWhenTheLibrariesAreThere() throws Exception {
        File installed = temp.newFolder("lib");
        Files.write(new File(installed, "libil2cpp.so").toPath(), new byte[]{1});
        assertEquals(installed, GameLibraries.locate(installed, List.of(), new File(temp.getRoot(), "cache")));
    }

    @Test public void extractsFromTheSplitAndAgainAfterAnUpdate() throws Exception {
        File installed = temp.newFolder("lib"), cache = new File(temp.getRoot(), "cache");
        String base = apk("base.apk", "assets/a"), split = apk("split.apk", "lib/arm64-v8a/libil2cpp.so", "lib/arm64-v8a/libunity.so", "lib/x86/libx.so");
        File found = GameLibraries.locate(installed, List.of(base, split), cache);
        assertArrayEquals(new String[]{".gck_ready", "libil2cpp.so", "libunity.so"}, java.util.Arrays.stream(found.list()).sorted().toArray());

        File library = new File(found, "libil2cpp.so");
        Files.write(library.toPath(), new byte[]{7});
        GameLibraries.locate(installed, List.of(base, split), cache);
        assertEquals("the second start reuses the files", 1, library.length());

        String update = apk("split2.apk", "lib/arm64-v8a/libil2cpp.so");
        GameLibraries.locate(installed, List.of(base, update), cache);
        assertEquals("split2.apklib/arm64-v8a/libil2cpp.so", new String(Files.readAllBytes(library.toPath())));
        assertFalse(new File(found, "libunity.so").exists());
    }

    @Test public void refusesA32BitGame() throws Exception {
        String apk = apk("base.apk", "lib/armeabi-v7a/libil2cpp.so");
        assertThrows(IOException.class, () -> GameLibraries.locate(null, List.of(apk), new File(temp.getRoot(), "cache")));
    }
}
