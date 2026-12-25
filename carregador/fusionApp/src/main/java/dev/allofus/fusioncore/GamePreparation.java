package dev.allofus.fusioncore;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import dev.allofus.fusioncore.tools.LibUnityDownloader;
import dev.allofus.fusioncore.tools.Marker;
import dev.allofus.fusioncore.tools.UnityBaseLibraries;
import dev.allofus.fusioncore.tools.Utilities;

/**
 * Creates the assemblies that mods use to call the game (BepInEx/interop) before the game starts. BepInEx would do it
 * inside the running game, which needs more memory than a tablet with 3.5 GB can give. Runs once per game version, and
 * a step that already ended is not repeated.
 */
final class GamePreparation {
    private static final String TAG = "GckPrepare";
    /** Change when preparador/ starts to give a different result. */
    private static final String VERSION = "1";

    interface Listener {
        void onProgress(int part, int percent);
    }

    private final Context context;
    private final File bepInEx;
    private final File runtime;
    private final File work;
    private final String key;

    GamePreparation(Context context, String gameApk, File bepInEx, File runtime, File work) {
        this.context = context;
        this.bepInEx = bepInEx;
        this.runtime = runtime;
        this.work = work;
        this.key = VERSION + " " + gameApk;
    }

    boolean isReady() {
        return Marker.matches(new File(bepInEx, "interop"), key);
    }

    void run(File library, File metadata, String unityVersion, Listener listener) throws IOException {
        // Left by BepInEx itself in older versions of this app.
        Utilities.deleteRecursive(new File(bepInEx, "dummy"));
        File unity = unityLibraries(unityVersion);

        File tools = new File(work, "tools");
        Utilities.extractZipFromAssets(context, "preparador.zip", tools);
        String assemblies = assemblies(tools, new File(bepInEx, "core"), runtime);

        File types = new File(work, "types");
        if (!Marker.matches(types, key)) {
            step(1, assemblies, listener, "read", library, metadata, unityVersion, types);
            Marker.write(types, key);
        }

        File interop = new File(bepInEx, "interop");
        step(2, assemblies, listener, "generate", types, unity, interop);
        Marker.write(interop, key);
        Utilities.deleteRecursive(types);
    }

    private File unityLibraries(String unityVersion) throws IOException {
        File folder = new File(bepInEx, "unity-libs");
        String url = UnityBaseLibraries.source(bepInEx, unityVersion);
        if (Marker.matches(folder, url)) return folder;
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Failed to create " + folder);
        File zip = new File(folder, url.substring(url.lastIndexOf('/') + 1));
        if (!zip.isFile() && !LibUnityDownloader.downloadUrlToFile(url, zip, null))
            throw new IOException(context.getString(R.string.prepare_failed_download));
        extractLibraries(zip, folder);
        Marker.write(folder, url);
        return folder;
    }

    static void extractLibraries(File zip, File folder) throws IOException {
        File[] old = folder.listFiles((dir, name) -> name.endsWith(".dll"));
        if (old != null) for (File file : old) if (!file.delete()) throw new IOException("Failed to delete " + file);
        int count = 0;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            byte[] buffer = new byte[64 * 1024];
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                String name = new File(entry.getName()).getName();
                if (entry.isDirectory() || !name.endsWith(".dll")) continue;
                try (OutputStream out = new FileOutputStream(new File(folder, name))) {
                    for (int read; (read = in.read(buffer)) != -1; ) out.write(buffer, 0, read);
                }
                count++;
            }
        }
        if (count == 0) throw new IOException("No libraries in " + zip);
    }

    /** The first folder that has a file wins, so the adjusted generator replaces the one of BepInEx. */
    static String assemblies(File... folders) {
        List<String> names = new ArrayList<>();
        StringBuilder paths = new StringBuilder();
        for (File folder : folders) {
            File[] files = folder.listFiles((dir, name) -> name.endsWith(".dll"));
            if (files == null) continue;
            for (File file : files) {
                if (names.contains(file.getName())) continue;
                names.add(file.getName());
                if (paths.length() > 0) paths.append(':');
                paths.append(file.getPath());
            }
        }
        return paths.toString();
    }

    private void step(int part, String assemblies, Listener listener, String name, Object... arguments) throws IOException {
        File progress = new File(work, "progress");
        File result = new File(work, "result");
        if ((progress.exists() && !progress.delete()) || (result.exists() && !result.delete())) throw new IOException("Failed to clear " + work);
        StringBuilder text = new StringBuilder(name).append('\n').append(progress.getPath());
        for (Object argument : arguments) text.append('\n').append(argument);

        long start = System.currentTimeMillis();
        listener.onProgress(part, 0);
        CountDownLatch ended = new CountDownLatch(1);
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName component, IBinder service) {
            }

            @Override
            public void onServiceDisconnected(ComponentName component) {
                // Before anything else: while bound, Android starts the service again.
                context.unbindService(this);
                ended.countDown();
            }
        };
        Intent intent = PrepareService.step(context, runtime, assemblies, text.toString(), result);
        if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT)) {
            context.unbindService(connection);
            throw new IOException("Failed to start " + name);
        }
        try {
            while (!ended.await(500, TimeUnit.MILLISECONDS)) {
                String percent = read(progress);
                if (!percent.isEmpty()) listener.onProgress(part, Integer.parseInt(percent));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
        Log.i(TAG, name + " took " + (System.currentTimeMillis() - start) / 1000 + " s, result " + read(result));
        if (!read(result).equals("0")) throw new IOException(context.getString(
                result.isFile() ? R.string.prepare_failed : ranOutOfMemory() ? R.string.prepare_failed_memory : R.string.prepare_failed_stopped, part));
    }

    private boolean ranOutOfMemory() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        for (ApplicationExitInfo exit : manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5)) {
            if (!exit.getProcessName().endsWith(":prepare")) continue;
            Log.w(TAG, "Step process: " + exit);
            return exit.getReason() == ApplicationExitInfo.REASON_LOW_MEMORY;
        }
        return false;
    }

    private static String read(File file) {
        byte[] buffer = new byte[16];
        try (InputStream in = new FileInputStream(file)) {
            int count = in.read(buffer);
            return count <= 0 ? "" : new String(buffer, 0, count).trim();
        } catch (IOException e) {
            return "";
        }
    }
}
