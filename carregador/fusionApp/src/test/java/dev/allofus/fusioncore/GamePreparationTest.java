package dev.allofus.fusioncore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dev.allofus.fusioncore.tools.UnityBaseLibraries;

/** The service itself needs a real device. Here a stand-in ends each step the way the test asks. */
@RunWith(RobolectricTestRunner.class)
public class GamePreparationTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final List<String> steps = new ArrayList<>();
    private String failing = "";
    private String failure;
    private int unbound;
    private File bepInEx;

    private final Context context = new ContextWrapper(ApplicationProvider.getApplicationContext()) {
        @Override
        public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            String[] arguments = intent.getStringExtra("arguments").split("\n");
            steps.add(arguments[0]);
            new Thread(() -> {
                try {
                    boolean fails = arguments[0].equals(failing);
                    if (!fails) assertTrue(new File(arguments[arguments.length - 1]).mkdirs());
                    String result = fails ? failure : "0";
                    if (result != null) write(new File(intent.getStringExtra("result")), result);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                connection.onServiceDisconnected(null);
            }).start();
            return true;
        }

        @Override
        public void unbindService(ServiceConnection connection) {
            unbound++;
        }
    };

    private static void write(File file, String text) throws IOException {
        Files.write(file.toPath(), text.getBytes());
    }

    @Before public void setUp() throws IOException {
        bepInEx = temp.newFolder("BepInEx");
        assertTrue(new File(bepInEx, "config").mkdirs() && new File(bepInEx, "unity-libs").mkdirs() && new File(bepInEx, "dummy").mkdirs());
        write(new File(bepInEx, "config/BepInEx.cfg"), "[IL2CPP]\nUpdateInteropAssemblies = true\nUnityBaseLibrariesSource = https://unity.bepinex.dev/libraries/{VERSION}.zip\nScanMethodRefs = true\nDumpDummyAssemblies = true\n");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(bepInEx, "unity-libs/2022.3.62.zip")))) {
            zip.putNextEntry(new ZipEntry("UnityEngine.dll"));
        }
    }

    private GamePreparation preparation(String apk) {
        return new GamePreparation(context, apk, bepInEx, temp.getRoot(), new File(temp.getRoot(), "work"));
    }

    private void run(GamePreparation preparation) throws IOException {
        preparation.run(new File("libil2cpp.so"), new File("global-metadata.dat"), "2022.3.62f3", (part, percent) -> { });
    }

    @Test public void runsOncePerGameVersion() throws IOException {
        assertFalse(preparation("a").isReady());
        run(preparation("a"));
        assertTrue(preparation("a").isReady());
        assertFalse(preparation("b").isReady());
        assertEquals(List.of("read", "generate"), steps);
        assertEquals(2, unbound);
        assertTrue(new File(bepInEx, "unity-libs/UnityEngine.dll").isFile());
        assertFalse(new File(bepInEx, "dummy").exists());
    }

    @Test public void keepsTheFirstStepWhenTheSecondIsKilled() throws IOException {
        failing = "generate";
        assertThrows(IOException.class, () -> run(preparation("a")));
        assertFalse(preparation("a").isReady());
        failing = "";
        run(preparation("a"));
        assertTrue(preparation("a").isReady());
        assertEquals(List.of("read", "generate", "generate"), steps);
    }

    @Test public void anErrorCodeIsAFailure() {
        failing = "read";
        failure = "1";
        assertThrows(IOException.class, () -> run(preparation("a")));
        assertEquals(List.of("read"), steps);
    }

    @Test public void theFirstFolderWins() throws IOException {
        File first = temp.newFolder("first"), second = temp.newFolder("second");
        write(new File(first, "A.dll"), "");
        write(new File(second, "A.dll"), "");
        write(new File(second, "B.dll"), "");
        write(new File(second, "c.txt"), "");
        assertEquals(first + "/A.dll:" + second + "/B.dll", GamePreparation.assemblies(first, second));
    }

    @Test public void bepInExLeavesThePreparationToTheApp() throws IOException {
        UnityBaseLibraries.leavePreparationToTheApp(bepInEx);
        assertEquals("[IL2CPP]\nUpdateInteropAssemblies = false\nUnityBaseLibrariesSource = https://unity.bepinex.dev/libraries/{VERSION}.zip\nScanMethodRefs = false\nDumpDummyAssemblies = false\n",
                new String(Files.readAllBytes(new File(bepInEx, "config/BepInEx.cfg").toPath())));
    }
}
