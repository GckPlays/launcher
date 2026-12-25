package dev.allofus.fusioncore.hooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;

import androidx.test.core.app.ApplicationProvider;

import com.google.android.gms.tasks.Task;
import com.google.android.play.core.assetpacks.AssetPackException;
import com.google.android.play.core.assetpacks.AssetPackManager;
import com.google.android.play.core.assetpacks.AssetPackManagerFactory;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.allofus.fusioncore.tools.CustomContextWrapper;

/** Uses Google's own library, the one the game calls, against a store that never answers. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = AssetDeliveryTest.InstalledStore.class, instrumentedPackages = "com.google.android.play.core.assetpacks.internal.ai")
public class AssetDeliveryTest {
    /** The simulator has no Play Store; the library only talks to the service when there is one. */
    @Implements(className = "com.google.android.play.core.assetpacks.internal.ai")
    public static class InstalledStore {
        @Implementation protected static boolean b(Context context) { return true; }
    }

    private final List<String> systemBinds = new ArrayList<>();
    private final List<ServiceConnection> systemUnbinds = new ArrayList<>();

    private final Context silentStore = new ContextWrapper(ApplicationProvider.getApplicationContext()) {
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) {
            systemBinds.add(intent.getAction());
            return true;
        }
        @Override public void unbindService(ServiceConnection connection) { systemUnbinds.add(connection); }
    };
    private final Context game = new CustomContextWrapper(silentStore, ApplicationProvider.getApplicationContext());

    @Test public void statesAndDownloadsFailRightAwayAsNotAvailable() throws Exception {
        AssetPackManager manager = AssetPackManagerFactory.getInstance(game);
        Task<?> data = manager.getPackStates(Collections.singletonList("UnityDataAssetPack"));
        Task<?> streaming = manager.getPackStates(Collections.singletonList("UnityStreamingAssetsPack"));
        assertNotAvailable(data);
        assertNotAvailable(streaming);
        // The game asks again later, on a new connection.
        assertNotAvailable(manager.getPackStates(Collections.singletonList("UnityDataAssetPack")));
        assertNotAvailable(manager.fetch(Collections.singletonList("UnityDataAssetPack")));
        assertTrue(systemBinds.isEmpty());
        assertTrue(systemUnbinds.isEmpty());
    }

    @Test public void otherServicesStillReachTheSystem() {
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {}
            @Override public void onServiceDisconnected(ComponentName name) {}
        };
        assertTrue(game.bindService(new Intent("other"), connection, Context.BIND_AUTO_CREATE));
        game.unbindService(connection);
        assertEquals(Collections.singletonList("other"), systemBinds);
        assertEquals(Collections.singletonList(connection), systemUnbinds);
        assertFalse(AssetDelivery.unbind(connection));
    }

    private static void assertNotAvailable(Task<?> task) throws Exception {
        for (int i = 0; i < 250 && !task.isComplete(); i++) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        assertTrue("no answer", task.isComplete());
        assertFalse(task.isSuccessful());
        assertEquals(AssetDelivery.API_NOT_AVAILABLE, ((AssetPackException) task.getException()).getErrorCode());
    }
}
