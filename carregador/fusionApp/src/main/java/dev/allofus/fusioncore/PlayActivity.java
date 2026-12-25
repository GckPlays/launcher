package dev.allofus.fusioncore;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import dev.allofus.fusioncore.loading.LoadingProgress;
import dev.allofus.fusioncore.loading.LoadingView;
import dev.allofus.fusioncore.tools.ModInbox;
import dev.allofus.fusioncore.tools.Utilities;

/**
 * Entry point for the launcher screens of this app. Takes the mods to load, or none, and opens the game with them.
 * Runs in its own process so that a game left open can be closed before the next start.
 */
public class PlayActivity extends AppCompatActivity {
    private static final String TAG = "FusionCore";
    public static final String EXTRA_FILES = "files";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_HASHES = "sha256";
    /** True when the person turned the animations off in the launcher. */
    public static final String EXTRA_CALM = "calm";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LoadingView.calm = getIntent().getBooleanExtra(EXTRA_CALM, false);
        LoadingProgress.restart();
        setContentView(R.layout.activity_bootstrap);
        Look.fullScreen(this);
        LoadingView loading = findViewById(R.id.loading);
        loading.setStatus(getString(R.string.play_receiving));
        loading.setProgress(LoadingProgress.reach(LoadingProgress.Step.MODS, 0));
        new Thread(this::receive, "mod-inbox").start();
    }

    private void receive() {
        File waiting = ModInbox.waiting(getFilesDir());
        File partial = new File(getFilesDir(), "gck-mods.partial");
        try {
            String[] files = getIntent().getStringArrayExtra(EXTRA_FILES);
            String[] names = getIntent().getStringArrayExtra(EXTRA_NAMES);
            String[] hashes = getIntent().getStringArrayExtra(EXTRA_HASHES);
            if (files == null || names == null || hashes == null || files.length != names.length || names.length != hashes.length) {
                throw new IOException("Incomplete request");
            }
            if (!Utilities.deleteRecursive(partial) || !Utilities.deleteRecursive(waiting)) throw new IOException("Failed to clear old mods");
            // An empty folder is also a request: it removes the mods of the last launch.
            if (!partial.mkdirs()) throw new IOException("Failed to create " + partial);
            for (int i = 0; i < names.length; i++) {
                try (InputStream in = new FileInputStream(files[i])) {
                    // One folder per mod, so that equal file names do not overwrite each other.
                    ModInbox.receive(in, names[i], hashes[i], new File(partial, String.valueOf(i)));
                }
            }
            if (!partial.renameTo(waiting)) throw new IOException("Failed to store the mods");
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Failed to receive mods", e);
            Utilities.deleteRecursive(partial);
            runOnUiThread(() -> {
                Toast.makeText(this, R.string.play_failed, Toast.LENGTH_LONG).show();
                finish();
            });
            return;
        }
        runOnUiThread(() -> {
            closeRunningGame();
            startActivity(new Intent(this, SelectorActivity.class)
                    .putExtra(SelectorActivity.EXTRA_LAUNCH_GCK, true)
                    .putExtra(EXTRA_CALM, LoadingView.calm)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            finish();
            //noinspection deprecation
            overridePendingTransition(0, 0);
        });
    }

    /** The game lives in this app's main process, and its mods can only be swapped by starting over. */
    private void closeRunningGame() {
        ActivityManager manager = getSystemService(ActivityManager.class);
        var processes = manager.getRunningAppProcesses();
        if (processes == null) return;
        for (var process : processes) {
            if (process.uid == Process.myUid() && process.processName.equals(getPackageName())) Process.killProcess(process.pid);
        }
    }
}
