package com.reicharch.app;

import android.content.Context;
import android.util.Log;


/**
 * Keeps the on-device session bootstrap ({@link Paths#SESSION_SCRIPT}) in sync
 * with the APK asset.
 *
 * The script is hot-editable (scripts/dev.sh pushes edits straight to the
 * device), so an existing copy is only replaced when the APK ships a different
 * version and the device copy was not edited by hand. Without this, a session
 * script installed by an older APK keeps running old mount logic: it bound
 * /dev/pts from Android and mounting/unmounting that shared mount broke PTY
 * allocation for every app on the device.
 */
final class SessionScript {

    private static final String TAG = "ReichArch";

    private static final String ASSET = "bootstrap/session.sh";
    private static final String STAMP = Paths.SESSION_SCRIPT + ".sha256";

    private SessionScript() {
    }

    /** Runs in the calling (non-UI) thread; safe to call on every app start. */
    static void refresh(Context context) {
        try {
            Context ctx = context.getApplicationContext();
            byte[] asset = RootAsset.read(ctx, ASSET);
            String mine = RootAsset.sha256(asset);

            String out = RootShell.exec(
                    "sha256sum '" + Paths.SESSION_SCRIPT + "' 2>/dev/null | cut -d' ' -f1; "
                            + "cat '" + STAMP + "' 2>/dev/null", 15_000).output;
            String onDevice = "";
            String installed = "";
            if (out != null && !out.isEmpty()) {
                String[] lines = out.split("\n");
                onDevice = lines[0].trim();
                if (lines.length > 1) {
                    installed = lines[1].trim();
                }
            }

            if (mine.equals(onDevice)) {
                return; // already current
            }
            boolean edited = !onDevice.isEmpty() && !onDevice.equals(installed);
            if (edited) {
                Log.i(TAG, "keeping hand-edited " + Paths.SESSION_SCRIPT);
                return;
            }
            if (RootAsset.install(ctx, asset, Paths.SESSION_SCRIPT, "755")) {
                RootShell.exec("printf '%s\\n' '" + mine + "' > '" + STAMP + "'", 10_000);
                Log.i(TAG, "refreshed " + Paths.SESSION_SCRIPT + " (" + mine.substring(0, 8) + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "session script refresh failed", t);
        }
    }

}
