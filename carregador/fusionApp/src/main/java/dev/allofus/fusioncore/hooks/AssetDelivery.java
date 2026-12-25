package dev.allofus.fusioncore.hooks;

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Answers the game's Play Asset Delivery requests with "not available".
 *
 * That is always the Play Store's own answer here, because the calling app is the launcher and not
 * the game, and the game then reads its installed splits. When the store's process is not running,
 * Android may never complete the binding, and the game waits forever on its loading screen.
 */
public final class AssetDelivery {
    static final String ACTION = "com.google.android.play.core.assetmoduleservice.BIND_ASSET_MODULE_SERVICE";
    static final int API_NOT_AVAILABLE = -5;

    private static final String SERVICE = "com.google.android.play.core.assetpacks.protocol.IAssetModuleService";
    private static final String CALLBACK = SERVICE + "Callback";
    private static final int ON_ERROR = 7;

    private static final Set<ServiceConnection> connections =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private AssetDelivery() {}

    /** Returns true when the binding was for asset delivery and has been handled here. */
    public static boolean bind(Intent intent, ServiceConnection connection) {
        if (intent == null || !ACTION.equals(intent.getAction())) return false;
        Log.i("AssetDelivery", "Answering asset delivery locally: not available");
        connections.add(connection);
        ComponentName name = new ComponentName("com.android.vending", "AssetModuleService");
        new Handler(Looper.getMainLooper()).post(() -> {
            if (connections.contains(connection)) connection.onServiceConnected(name, new Unavailable());
        });
        return true;
    }

    /** Returns true when the connection was opened by {@link #bind}. */
    public static boolean unbind(ServiceConnection connection) {
        return connections.remove(connection);
    }

    private static final class Unavailable extends Binder {
        private final Handler handler = new Handler(Looper.getMainLooper());

        // A name of its own: the library must find no local interface and talk through parcels.
        Unavailable() { attachInterface(null, "dev.allofus.fusioncore.AssetDelivery"); }

        @Override protected boolean onTransact(int code, @NonNull Parcel data, Parcel reply, int flags)
                throws RemoteException {
            int bundles;
            boolean list = false;
            switch (code) {
                case 2: case 12: case 14: list = true; bundles = 1; break;
                case 5: case 10: bundles = 1; break;
                case 6: case 7: case 9: case 11: case 13: bundles = 2; break;
                default: return super.onTransact(code, data, reply, flags);
            }
            data.enforceInterface(SERVICE);
            data.readString();
            if (list) data.createTypedArrayList(Bundle.CREATOR);
            for (int i = 0; i < bundles; i++) {
                if (data.readInt() != 0) Bundle.CREATOR.createFromParcel(data);
            }
            IBinder callback = data.readStrongBinder();
            if (callback != null) handler.post(() -> sendError(callback));
            return true;
        }

        private static void sendError(IBinder callback) {
            Parcel data = Parcel.obtain();
            try {
                Bundle error = new Bundle();
                error.putInt("error_code", API_NOT_AVAILABLE);
                data.writeInterfaceToken(CALLBACK);
                data.writeInt(1);
                error.writeToParcel(data, 0);
                callback.transact(ON_ERROR, data, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                Log.w("AssetDelivery", "Could not answer the game", e);
            } finally {
                data.recycle();
            }
        }
    }
}
