package dev.allofus.fusioncore;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

/** The green window over the loading screen (message_panel.xml). It stays until the person answers. */
final class MessagePanel {
    private MessagePanel() {
    }

    /** Without an action it only has the button that goes back to the launcher. */
    static void show(Activity activity, @StringRes int title, CharSequence text, @StringRes int actionLabel, @Nullable Runnable action) {
        View panel = activity.findViewById(R.id.message);
        TextView titleView = panel.findViewById(R.id.message_title);
        titleView.setText(title);
        ((TextView) panel.findViewById(R.id.message_text)).setText(text);
        TextView button = panel.findViewById(R.id.message_action);
        button.setVisibility(action == null ? View.GONE : View.VISIBLE);
        if (action != null) {
            button.setText(actionLabel);
            button.setOnClickListener(view -> action.run());
        }
        panel.findViewById(R.id.message_back).setOnClickListener(view -> activity.finish());
        View content = (View) titleView.getParent();
        DisplayMetrics screen = activity.getResources().getDisplayMetrics();
        ViewGroup.LayoutParams size = content.getLayoutParams();
        size.width = Math.min(Math.round(520 * screen.density), screen.widthPixels - Math.round(32 * screen.density));
        content.setLayoutParams(size);
        Look.apply(panel);
        panel.setVisibility(View.VISIBLE);
    }

    static void hide(Activity activity) {
        activity.findViewById(R.id.message).setVisibility(View.GONE);
    }
}
