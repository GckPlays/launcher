package dev.allofus.fusioncore;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.nio.file.Files;

import dev.allofus.fusioncore.tools.ModInbox;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {30, 35})
public class PlayActivityTest {
    private static final String HASH = "9834876dcfb05cb167a5c24953eba58c4ac89b1adf57f28f2f9d09af107ee8f0"; // "aaa"
    private final Application app = ApplicationProvider.getApplicationContext();
    private final File mod = new File(ModInbox.waiting(app.getFilesDir()), "0/Mod.dll");

    private Intent send(String hash) throws Exception {
        File sent = new File(app.getFilesDir(), "sent");
        Files.write(sent.toPath(), "aaa".getBytes());
        Intent intent = new Intent(app, PlayActivity.class)
                .putExtra(PlayActivity.EXTRA_FILES, new String[]{sent.getPath()})
                .putExtra(PlayActivity.EXTRA_NAMES, new String[]{"Mod.dll"})
                .putExtra(PlayActivity.EXTRA_HASHES, new String[]{hash});
        return open(intent);
    }

    private Intent open(Intent intent) throws Exception {
        PlayActivity activity = Robolectric.buildActivity(PlayActivity.class, intent).setup().get();
        for (int i = 0; i < 200 && !activity.isFinishing(); i++) {
            Thread.sleep(10);
            ShadowLooper.idleMainLooper();
        }
        assertTrue(activity.isFinishing());
        return Shadow.<ShadowApplication>extract(app).getNextStartedActivity();
    }

    @Test public void storesTheModAndOpensTheGame() throws Exception {
        Intent next = send(HASH);
        assertNotNull(next);
        assertEquals(SelectorActivity.class.getName(), next.getComponent().getClassName());
        assertTrue(next.getBooleanExtra(SelectorActivity.EXTRA_LAUNCH_GCK, false));
        assertArrayEquals("aaa".getBytes(), Files.readAllBytes(mod.toPath()));
    }

    @Test public void opensWithoutMods() throws Exception {
        String[] none = {};
        assertNotNull(open(new Intent(app, PlayActivity.class).putExtra(PlayActivity.EXTRA_FILES, none)
                .putExtra(PlayActivity.EXTRA_NAMES, none).putExtra(PlayActivity.EXTRA_HASHES, none)));
        assertArrayEquals(none, ModInbox.waiting(app.getFilesDir()).list());
    }

    @Test public void refusesAChangedFile() throws Exception {
        assertNull(send(HASH.replace('9', '8')));
        assertFalse(mod.exists());
    }
}
