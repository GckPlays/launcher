package dev.allofus.fusioncore;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Runs one step of the preparation (preparador/Prepare.cs) in its own process, then ends that process. That is the
 * only sure way to give all of the memory back before the next step or the game. The caller learns that a step ended
 * when the connection drops, and that it worked by the result file.
 */
public final class PrepareService extends Service {
    private static final String TAG = "GckPrepare";
    // Cpp2IL and the generator go deep into generic types.
    private static final long STACK_SIZE = 64L * 1024 * 1024;
    private boolean started;

    static Intent step(Context context, File runtime, String assemblies, String arguments, File result) {
        return new Intent(context, PrepareService.class)
                .putExtra("runtime", runtime.getPath()).putExtra("assemblies", assemblies)
                .putExtra("arguments", arguments).putExtra("result", result.getPath());
    }

    @Override
    public IBinder onBind(Intent intent) {
        if (!started) {
            started = true;
            new Thread(null, () -> work(intent), "prepare", STACK_SIZE).start();
        }
        return new android.os.Binder();
    }

    private void work(Intent intent) {
        try {
            System.loadLibrary("gckprepare");
            int code = run(getApplicationInfo().nativeLibraryDir, intent.getStringExtra("runtime"),
                    intent.getStringExtra("assemblies"), intent.getStringExtra("arguments"));
            Log.i(TAG, "Step ended with " + code);
            try (OutputStream out = new FileOutputStream(intent.getStringExtra("result"))) {
                out.write(Integer.toString(code).getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | LinkageError e) {
            Log.e(TAG, "Step failed", e);
        } finally {
            Process.killProcess(Process.myPid());
        }
    }

    private static native int run(String nativeLibraries, String runtime, String assemblies, String arguments);
}
