package dev.allofus.fusioncore.loading;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.Process;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowEnvironment;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import dev.allofus.fusioncore.BootstrapActivity;
import dev.allofus.fusioncore.GameSettingsActivity;
import dev.allofus.fusioncore.PlayActivity;
import dev.allofus.fusioncore.R;
import dev.allofus.fusioncore.SelectorActivity;
import dev.allofus.fusioncore.tools.JniBridge;

/** With -Pgck.shots=folder it also saves pictures of the screens. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "w1000dp-h600dp-land-xhdpi")
public class LoadingViewTest {
    private final Application app = ApplicationProvider.getApplicationContext();

    @Before public void prepare() {
        LoadingArt.config = Bitmap.Config.ARGB_8888; // the test draws without a graphics card
        LoadingProgress.restart();
        LoadingView.calm = true; // the simulator waits for the screen to stop
    }

    @After public void restore() {
        LoadingView.calm = false;
    }

    private static LoadingArt art(LoadingView view) throws Exception {
        Field field = LoadingView.class.getDeclaredField("art");
        field.setAccessible(true);
        return (LoadingArt) field.get(view);
    }

    private static void waitForArt(LoadingView view) throws Exception {
        for (int i = 0; i < 400 && art(view) == null; i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(art(view));
    }

    private static Bitmap shot(View view, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        save(bitmap, name);
        return bitmap;
    }

    private static void save(Bitmap bitmap, String name) throws Exception {
        String folder = System.getProperty("gck.shots");
        if (folder == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private Intent play() {
        return new Intent(app, PlayActivity.class).putExtra(PlayActivity.EXTRA_CALM, true);
    }

    @Test public void drawsInEveryScreenFormat() throws Exception {
        Activity activity = Robolectric.buildActivity(PlayActivity.class, play()).setup().get();
        LoadingView view = activity.findViewById(R.id.loading);
        waitForArt(view);
        view.setStatus("Adaptando o jogo aos mods, etapa 1 de 2 (só na primeira vez)");
        view.setDetails("Leva alguns minutos. Deixe esta tela aberta.");
        LoadingView.calm = false;
        int[][] sizes = {{2000, 1200}, {2400, 1080}, {1080, 2400}, {1280, 720}};
        for (int[] size : sizes) {
            view.measure(View.MeasureSpec.makeMeasureSpec(size[0], View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size[1], View.MeasureSpec.EXACTLY));
            view.layout(0, 0, size[0], size[1]);
            Bitmap bitmap = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
            view.setProgress(0.47f);
            Field shown = LoadingView.class.getDeclaredField("shown");
            shown.setAccessible(true);
            shown.setFloat(view, 0.47f);
            // An hour and a month of use: the scene depends on the clock and must not run out.
            for (double time : new double[]{3600.4, 2_592_000.7}) {
                view.draw(new Canvas(bitmap), time);
                assertTrue(bitmap.getPixel(size[0] / 2, size[1] / 2) != 0);
            }
            save(bitmap, "loading-" + size[0] + "x" + size[1]);
        }
        String frames = System.getProperty("gck.frames");
        if (frames == null) return;
        Bitmap bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 240; i++) {
            Field shown = LoadingView.class.getDeclaredField("shown");
            shown.setAccessible(true);
            shown.setFloat(view, i / 239f);
            view.draw(new Canvas(bitmap), 3600 + i / 30.0);
            try (FileOutputStream out = new FileOutputStream(new File(frames, String.format("%03d.jpg", i)))) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
            }
        }
    }

    @Test public void givesTheMemoryBackWhenTheGameAppears() throws Exception {
        Activity activity = Robolectric.buildActivity(PlayActivity.class, play()).setup().get();
        LoadingView view = activity.findViewById(R.id.loading);
        waitForArt(view);
        view.setId(R.id.loader);
        JniBridge.SetLoadingText(activity, "Loading [PartyMod 0.20.8]");
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Carregando PartyMod 0.20.8", view.getStatus().toString());
        JniBridge.SetLoadingState(activity, false);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertEquals(View.GONE, view.getVisibility());
        assertNull(art(view));
    }

    @Test public void aFailureStaysOnTheScreen() throws Exception {
        Activity activity = Robolectric.buildActivity(BootstrapActivity.class, new Intent(app, BootstrapActivity.class)).setup().get();
        waitForArt(activity.findViewById(R.id.loading));
        assertEquals(View.VISIBLE, activity.findViewById(R.id.message).getVisibility());
        assertEquals(app.getString(R.string.bootstrap_failed), ((TextView) activity.findViewById(R.id.message_text)).getText().toString());
        shot(activity.getWindow().getDecorView(), "loader-erro");
        activity.findViewById(R.id.message_back).performClick();
        assertTrue(activity.isFinishing());
    }

    @Test public void asksForThePermissionBeforeOpeningTheSettings() throws Exception {
        ShadowEnvironment.addExternalDir("sdcard"); // the permission is checked for a storage, and the simulator starts without one
        shadowOf(app.getSystemService(AppOpsManager.class)).setMode("android:manage_external_storage", Process.myUid(), app.getPackageName(), AppOpsManager.MODE_ERRORED);
        Activity activity = Robolectric.buildActivity(SelectorActivity.class, new Intent(app, SelectorActivity.class)
                .putExtra(SelectorActivity.EXTRA_LAUNCH_GCK, true).putExtra(PlayActivity.EXTRA_CALM, true)).setup().get();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
        waitForArt(activity.findViewById(R.id.loading));
        assertEquals(View.VISIBLE, activity.findViewById(R.id.message).getVisibility());
        assertNull(shadowOf(activity).getNextStartedActivity());
        shot(activity.getWindow().getDecorView(), "loader-permissao");
        activity.findViewById(R.id.message_action).performClick();
        assertEquals(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Config(sdk = 29) // before Android 11 there is no such permission
    @Test public void theOtherScreensOpen() throws Exception {
        Activity selector = Robolectric.buildActivity(SelectorActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
        assertEquals(View.VISIBLE, selector.findViewById(R.id.selector_empty).getVisibility());
        shot(selector.getWindow().getDecorView(), "loader-jogos");
        Activity settings = Robolectric.buildActivity(GameSettingsActivity.class, new Intent(app, GameSettingsActivity.class)
                .putExtra(GameSettingsActivity.EXTRA_PACKAGE_NAME, app.getPackageName())).setup().get();
        shot(settings.getWindow().getDecorView(), "loader-ajustes");
    }
}
