package dev.allofus.fusioncore.tools;

import android.util.Log;

import java.io.File;
import java.io.IOException;

/** Saves this app's own log while the game runs, so that a crash can be sent without a computer. */
public final class GameLog {
    private GameLog() {
    }

    public static void start() {
        File file = new File(Utilities.getExternalFusionCoreDirectory(null, null), "registro.txt");
        try {
            if (file.exists() && !file.delete()) throw new IOException("Failed to clear " + file);
            new ProcessBuilder("logcat", "-b", "main,crash", "-v", "threadtime", "-T", "1", "-f", file.getAbsolutePath(), "-r", "8192", "-n", "1")
                    .redirectErrorStream(true).start();
        } catch (IOException e) {
            Log.w("FusionCore", "Failed to save the log", e);
        }
    }
}
