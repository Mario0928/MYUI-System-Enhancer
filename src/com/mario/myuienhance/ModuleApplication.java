package com.mario.myuienhance;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;

import com.mario.myuienhance.camstab.StabConfig;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class ModuleApplication extends Application
        implements XposedServiceHelper.OnServiceListener {
    private static final String TAG = "MYUI-RemotePreferences";

    private XposedService service;
    private SharedPreferences remote;

    @Override
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
    }

    @Override
    public synchronized void onServiceBind(XposedService boundService) {
        service = boundService;
        try {
            remote = boundService.getRemotePreferences(StabConfig.PREFS_NAME);
            SharedPreferences local = StabConfig.openLocalPreferences(this);
            String localJson = local.getString(StabConfig.KEY_JSON, null);
            String remoteJson = remote.getString(StabConfig.KEY_JSON, null);
            if (localJson != null && !localJson.equals(remoteJson)) {
                publishCameraConfig(localJson);
            } else if (localJson == null && remoteJson != null) {
                local.edit().putString(StabConfig.KEY_JSON, remoteJson).commit();
            } else if (remoteJson == null) {
                publishCameraConfig(new StabConfig().toJson());
            }
        } catch (RuntimeException failure) {
            remote = null;
            Log.w(TAG, "Could not connect camera settings to LSPosed", failure);
        }
    }

    @Override
    public synchronized void onServiceDied(XposedService deadService) {
        if (service == deadService) {
            service = null;
            remote = null;
        }
    }

    public synchronized boolean isCameraConfigConnected() {
        return remote != null;
    }

    public synchronized void saveCameraConfig(String json) {
        if (StabConfig.openLocalPreferences(this).edit()
                .putString(StabConfig.KEY_JSON, json).commit()) {
            publishCameraConfig(json);
        } else {
            Log.w(TAG, "Could not save local camera settings");
        }
    }

    private void publishCameraConfig(String json) {
        if (remote == null) return;
        try {
            if (!remote.edit().putString(StabConfig.KEY_JSON, json).commit()) {
                Log.w(TAG, "LSPosed could not save camera settings");
            }
        } catch (RuntimeException failure) {
            Log.w(TAG, "Could not publish camera settings to LSPosed", failure);
        }
    }
}
