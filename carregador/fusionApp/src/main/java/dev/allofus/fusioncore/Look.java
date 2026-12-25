package dev.allofus.fusioncore;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** The look of GCK Launcher: its fonts, which come from its assets, and the colors that code needs (colors.xml has the rest). */
public final class Look {
    public static final int TEXT = 0xFFEFFBF6;
    public static final int MUTED = 0xFF9FC4B5;
    private static final String TITLE = "title";

    private static Typeface title;
    private static Typeface text;

    private Look() {
    }

    public static Typeface title(Context context) {
        if (title == null) title = font(context, "Amongus.ttf");
        return title;
    }

    public static Typeface text(Context context) {
        if (text == null) text = font(context, "VCR_OSD_Mono.ttf");
        return text;
    }

    private static Typeface font(Context context, String file) {
        try {
            return Typeface.createFromAsset(context.getAssets(), "Fonts/" + file);
        } catch (RuntimeException e) {
            // The fonts of GCK are not in the repository, and a build can lack them.
            Log.w("FusionCore", "No font " + file);
            return Typeface.DEFAULT_BOLD;
        }
    }

    /** Texts with the tag "title" get the font of the titles, and the others the font of the texts. */
    static void apply(View view) {
        if (view instanceof TextView one) one.setTypeface(TITLE.equals(view.getTag()) ? title(view.getContext()) : text(view.getContext()));
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i));
    }

    /** No system bars, like the launcher and the game. */
    static void fullScreen(Activity activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.systemBars());
    }
}
