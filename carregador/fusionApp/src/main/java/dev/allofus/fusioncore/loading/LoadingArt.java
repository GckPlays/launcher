package dev.allofus.fusioncore.loading;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

/**
 * The drawings of the loading screen, shared by the screens of one process and dropped when none of them shows it, so
 * that the game keeps the memory. They come from the assets of GCK Launcher.
 */
final class LoadingArt {
    private static final String TAG = "GckLoading";
    /** The colors of the crewmates that float by, the same ones of the menu. */
    static final String[] CREW = {"red", "orange", "cyan", "lime"};
    /** Pixels only in the graphics memory, without a second copy in the app. */
    static Bitmap.Config config = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? Bitmap.Config.HARDWARE : Bitmap.Config.ARGB_8888;

    private static final Set<LoadingView> users = new HashSet<>();
    private static LoadingArt shared;
    private static boolean loading;

    final Bitmap space, window, glow, walk, walkShadow, hat, panel, panelShadow, bar, barOverlay, text;
    final Bitmap[] crew = new Bitmap[CREW.length];

    private LoadingArt(AssetManager assets) throws IOException {
        space = read(assets, "Loading/space.png");
        window = read(assets, "Loading/window.png");
        glow = read(assets, "Loading/glow.png");
        walk = read(assets, "Loading/walk.png");
        walkShadow = read(assets, "Loading/walk_shadow.png");
        hat = read(assets, "Loading/hat.png");
        panel = read(assets, "Loading/panel.png");
        panelShadow = read(assets, "Loading/panel_shadow.png");
        bar = read(assets, "Loading/bar.png");
        barOverlay = read(assets, "Loading/bar_overlay.png");
        text = read(assets, "Loading/text.png");
        for (int i = 0; i < CREW.length; i++) crew[i] = read(assets, "Menu/" + CREW[i] + ".png");
    }

    private static Bitmap read(AssetManager assets, String name) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = config;
        options.inScaled = false;
        try (InputStream in = assets.open(name)) {
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
            if (bitmap == null) throw new IOException("Not an image: " + name);
            return bitmap;
        }
    }

    /** Main thread only. The view gets the art now or later, through {@link LoadingView#setArt}. */
    static void acquire(LoadingView view) {
        users.add(view);
        if (shared != null) {
            view.setArt(shared);
            return;
        }
        if (loading) return;
        loading = true;
        Context context = view.getContext().getApplicationContext() != null ? view.getContext().getApplicationContext() : view.getContext();
        AssetManager assets = context.getAssets();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            LoadingArt art = null;
            try {
                art = new LoadingArt(assets);
            } catch (IOException e) {
                // The texts and the progress still show.
                Log.e(TAG, "Failed to read the art", e);
            }
            LoadingArt result = art;
            main.post(() -> {
                loading = false;
                if (result == null || users.isEmpty()) return;
                shared = result;
                for (LoadingView user : users) user.setArt(result);
            });
        }, "loading-art").start();
    }

    static void release(LoadingView view) {
        users.remove(view);
        view.setArt(null);
        if (users.isEmpty()) shared = null;
    }
}
