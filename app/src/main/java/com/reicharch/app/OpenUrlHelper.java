package com.reicharch.app;

import android.content.Context;
import android.util.Log;

/**
 * Keeps /usr/local/bin/xdg-open in the rootfs in sync with the APK asset.
 * Without it opencode's link opener fails with an xdg-open spawn error; the
 * helper spools URLs for the app's root watchdog to deliver as Android VIEW
 * intents.
 */
final class OpenUrlHelper {

    private static final String TAG = "ReichArch";
    private static final String ASSET = "bootstrap/xdg-open";
    private static final String DEST = Paths.ROOTFS + "/usr/local/bin/xdg-open";

    private OpenUrlHelper() {
    }

    static void refresh(Context ctx) {
        try {
            byte[] asset = RootAsset.read(ctx, ASSET);
            String mine = RootAsset.sha256(asset);
            RootShell.Result r = RootShell.exec(
                    "sha256sum " + RootAsset.shq(DEST)
                            + " 2>/dev/null | cut -d' ' -f1", 10_000);
            if (r.ok() && mine.equals(r.output.trim())) {
                return;
            }
            if (RootAsset.install(ctx, asset, DEST, "755")) {
                Log.i(TAG, "installed " + DEST + " (" + mine.substring(0, 8) + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "xdg-open helper sync failed", t);
        }
    }
}
