package com.xiaodi.tripsync;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver.PendingResult;
import android.os.Build;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/**
 * LSPosed entry. Scope: "AI出行" (com.motorola.cn.smartservice) only.
 *
 * A root side daemon (tools/tripsyncd.sh) exports trips from the 12306 / 航旅纵横 caches and
 * sends them here with
 *     am broadcast -a com.xiaodi.tripsync.PUSH --es payload '<json>'
 * The receiver is registered twice on purpose:
 *   - not exported: only the app itself, root and the system can reach it (preferred path);
 *   - exported, but guarded by android.permission.DUMP: fallback for ROMs that skip the first.
 */
public final class TripSyncModule implements IXposedHookLoadPackage {

    private static final String APPLICATION = "com.motorola.cn.smartservice.SmartServiceApplication";
    private static final int FLAG_RECEIVER_EXPORTED = 2;
    private static final int FLAG_RECEIVER_NOT_EXPORTED = 4;

    /** Guards against the two registrations delivering the same broadcast twice. */
    private static String lastPayload = "";
    private static long lastAt = 0;
    private static final Object LOCK = new Object();

    @Override
    public void handleLoadPackage(final LoadPackageParam lpparam) throws Throwable {
        if (!TripModel.AI_TRAVEL_PKG.equals(lpparam.packageName)) {
            return;
        }
        XposedBridge.log(TripModel.TAG + ": v" + TripModel.VERSION + " loaded into "
                + lpparam.packageName + " (Android " + Build.VERSION.RELEASE + ")");

        // Every hook is guarded: a failed hook must never take AI出行 down.
        try {
            XposedHelpers.findAndHookMethod(APPLICATION, lpparam.classLoader, "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                onAppCreated((Application) param.thisObject);
                            } catch (Throwable t) {
                                XposedBridge.log(TripModel.TAG + ": setup failed: " + t);
                                TripModel.log("setup failed: " + t);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TripModel.TAG + ": application hook failed: " + t);
        }
    }

    private static void onAppCreated(final Application app) {
        TripModel.log("active in AI出行 process, uid=" + app.getApplicationInfo().uid);
        AiTravelBridge.selfCheck(app);

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !TripModel.ACTION_PUSH.equals(intent.getAction())) {
                    return;
                }
                final String payload = intent.getStringExtra(TripModel.EXTRA_PAYLOAD);
                if (payload == null || payload.length() == 0) {
                    TripModel.log("push received without payload");
                    return;
                }
                synchronized (LOCK) {
                    if (payload.equals(lastPayload) && System.currentTimeMillis() - lastAt < 60000L) {
                        TripModel.log("duplicate delivery ignored");
                        return;
                    }
                    lastPayload = payload;
                    lastAt = System.currentTimeMillis();
                }
                TripModel.log("push received, " + payload.length() + " chars");
                // Keep the process alive until the writes are done (must be called before returning).
                final PendingResult pending;
                try {
                    pending = goAsync();
                } catch (Throwable ignored) {
                    applyAsync(app, payload, null);
                    return;
                }
                applyAsync(app, payload, pending);
            }
        };
        IntentFilter filter = new IntentFilter(TripModel.ACTION_PUSH);
        try {
            app.registerReceiver(receiver, filter, null, null, FLAG_RECEIVER_NOT_EXPORTED);
            TripModel.log("receiver registered (not exported)");
        } catch (Throwable t) {
            TripModel.log("not-exported receiver registration failed: " + t);
        }
        try {
            app.registerReceiver(receiver, filter, "android.permission.DUMP", null, FLAG_RECEIVER_EXPORTED);
            TripModel.log("receiver registered (exported, DUMP permission)");
        } catch (Throwable t) {
            TripModel.log("exported receiver registration failed: " + t);
        }
    }

    private static void applyAsync(final Context ctx, final String payload, final PendingResult pending) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AiTravelBridge.Result r = AiTravelBridge.apply(ctx, payload);
                    TripModel.log("sync finished: " + r.text());
                } catch (Throwable t) {
                    XposedBridge.log(t);
                    TripModel.log("sync failed: " + t);
                } finally {
                    if (pending != null) {
                        pending.finish();
                    }
                }
            }
        }, "MotoTripSync-apply").start();
    }
}
