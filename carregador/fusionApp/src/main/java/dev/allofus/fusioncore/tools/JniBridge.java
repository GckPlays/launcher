package dev.allofus.fusioncore.tools;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.util.Locale;

import dev.allofus.fusioncore.R;
import dev.allofus.fusioncore.loading.LoadingProgress;
import dev.allofus.fusioncore.loading.LoadingView;

public class JniBridge {
    private static final String TAG = "JniBridge";

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static Runnable timerRunnable;

    public static void SetLoadingState(Activity activity, boolean enabled) {
        activity.runOnUiThread(() -> {
            LoadingView view = activity.findViewById(R.id.loader);
            if (view == null) {
                Log.e(TAG, "Could not set loading state, view is null!");
                return;
            }

            view.animate().cancel();
            if (enabled) {
                view.setAlpha(1);
                view.setVisibility(View.VISIBLE);
            } else {
                view.setProgress(LoadingProgress.reach(LoadingProgress.Step.DONE, 0));
                view.animate().alpha(0).setDuration(300).withEndAction(() -> view.setVisibility(View.GONE));
            }
            Log.i(TAG, "Set loading state to "+enabled);

            if (!enabled && timerRunnable != null) {
                handler.removeCallbacks(timerRunnable);
            }
        });
    }

    public static void SetLoadingText(Activity activity, String text) {
        activity.runOnUiThread(() -> {
            LoadingView view = activity.findViewById(R.id.loader);
            if (view == null) {
                Log.e(TAG, "Could not set loading text, view is null!");
                return;
            }

            view.setStatus(LoadingProgress.describe(text));
            view.setProgress(LoadingProgress.advanceGame());
            view.setDetails("");
            Log.i(TAG, "Set loading text to "+text);

            // reset timer
            if (timerRunnable != null) {
                handler.removeCallbacks(timerRunnable);
            }

            timerRunnable = new Runnable() {
                private int elapsedSeconds = 0;

                @Override
                public void run() {
                    elapsedSeconds++;
                    int minutes = elapsedSeconds / 60;
                    int seconds = elapsedSeconds % 60;

                    view.setDetails(String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds));

                    handler.postDelayed(this, 1000);
                }
            };
            handler.post(timerRunnable);
        });
    }
}
