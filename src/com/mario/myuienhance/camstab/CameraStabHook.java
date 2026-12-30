package com.mario.myuienhance.camstab;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.InputConfiguration;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.util.Range;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.mario.myuienhance.hooks.PackageHook;
import com.mario.myuienhance.hooks.HookCallback;
import com.mario.myuienhance.hooks.HookBridge;
import com.mario.myuienhance.hooks.HookReflection;
import com.mario.myuienhance.hooks.PackageContext;

/**
 * myui系统增强 - 通用框架级 Camera1 + Camera2 + 陀螺仪五层防抖 Hook
 * 仅 Hook 标准 Android Framework 类（android.hardware.Camera / camera2 / Activity / View），
 * 不依赖微信或任何第三方应用的特定版本与私有混淆类，全版本通用。
 * 作者: Mario
 */
public final class CameraStabHook implements PackageHook {
    private static final String TAG = "MYUI-CamStab";
    private static final String MOTO_CAMERA_PACKAGE = "com.motorola.camera5";
    private static final int VIDEO_STAB_MODE_ON = 1;
    private static final int VIDEO_STAB_MODE_PREVIEW = 2; // Android 13+ PREVIEW_STABILIZATION

    private static final String KEY_QTI_ENABLE_MFNR = "org.codeaurora.qcamera3.sessionParameters.enableMFNR";

    private static final class CameraCaps {
        boolean isFront;
        boolean supportsOis;
        boolean supportsVideoEis;
        boolean supportsPreviewEis;
        boolean supportsActionScene;
        boolean supportsSportsScene;
        boolean supportsContinuousPictureAf;
        boolean supportsHighQualityEdge;
        boolean supportsHighQualityNr;
        boolean supportsMfnrSessionKey;
        CaptureRequest.Key<?> mfnrSessionKey;
        boolean supportsVstabSessionKey;
        Range<Integer> balancedFastFps;
        Range<Integer> strongFastFps;
    }

    private static volatile String sPkgName = "";
    private static volatile Context sAppContext;
    private static volatile StabConfig sConfig = new StabConfig();
    private static SharedPreferences remotePrefs;
    private static final SharedPreferences.OnSharedPreferenceChangeListener CONFIG_LISTENER =
            (preferences, key) -> {
                if (key == null || StabConfig.KEY_JSON.equals(key)) {
                    refreshConfig(preferences);
                }
            };
    private static volatile boolean sIpcRegistered = false;
    private static volatile boolean sCameraActive = false;
    private static volatile String sLastCamera2Id = "0";
    private static volatile int sLastCamera1Id = 0;
    private static volatile boolean sLastIsFront = false;

    private static final ConcurrentHashMap<String, CameraCaps> sCapsCache = new ConcurrentHashMap<String, CameraCaps>();
    private static volatile CaptureRequest.Key<Integer> sMfnrKey;
    private static volatile boolean sMfnrKeyResolved = false;

    private static final ThreadLocal<Boolean> sInTakePictureBypass = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };
    private static final ThreadLocal<Boolean> sInSessionBuildBypass = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return Boolean.FALSE; }
    };

    private static final AtomicInteger sHwEisCount = new AtomicInteger(0);
    private static final AtomicInteger sSessionParamCount = new AtomicInteger(0);
    private static final AtomicInteger sMfnrCount = new AtomicInteger(0);
    private static final AtomicInteger sFastShutterCount = new AtomicInteger(0);
    private static volatile String sLastApiUsed = "尚无相机调用";
    private static volatile String sLastEvent = "等待相机开启";

    @Override
    public void install(PackageContext lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        if (Process.isIsolated()) return;
        String pkg = lpparam.packageName;
        String proc = lpparam.processName != null ? lpparam.processName : pkg;
        String lowerProc = proc.toLowerCase(Locale.US);
        // 跳过纯后台推送、WebView、隔离、辅助子进程，避免无谓 Hook 引发崩溃或额外开销
        if (lowerProc.contains(":push") || lowerProc.contains(":msf")
                || lowerProc.contains(":sandboxed_process") || lowerProc.contains(":webview")
                || lowerProc.contains(":gpu") || lowerProc.contains(":isolated")
                || lowerProc.contains(":daemon") || lowerProc.contains(":channel")
                || lowerProc.contains(":patch") || lowerProc.contains(":crash")
                || lowerProc.contains(":report")) {
            return;
        }
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg) || StabConfig.MODULE_PKG.equals(pkg)) {
            return;
        }
        sPkgName = pkg;
        connectRemoteConfig();

        HookBridge.log(TAG + ": loaded in " + proc
                + " (enabled=" + sConfig.enabled
                + ", hwEis=" + sConfig.hwEisEnabled
                + ", mfnr=" + sConfig.hwMfnrZslEnabled
                + ", fastShutter=" + sConfig.fastShutterMode
                + ", steady=" + sConfig.steadyShutterEnabled
                + ", previewGyro=" + (sConfig.previewGyroEnabled && supportsPreviewOverlay()) + ")");

        hookApplicationAndActivity();
        hookCamera1();
        hookCamera2(lpparam.classLoader);
    }

    private void hookApplicationAndActivity() {
        try {
            HookReflection.findAndHookMethod(Application.class, "onCreate", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Context) {
                        ensureAppInitialized((Context) param.thisObject);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "hook Application.onCreate failed: " + t.getMessage());
        }

        try {
            HookReflection.findAndHookMethod(Activity.class, "onResume", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity) {
                        Activity act = (Activity) param.thisObject;
                        ensureAppInitialized(act);
                        if (supportsPreviewOverlay()) {
                            PreviewStabilizerOverlay.get().setCurrentActivity(act);
                        }
                        updateDisplayRotation(act);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "hook Activity.onResume failed: " + t.getMessage());
        }

        // Moto renders a full-screen GL surface behind its bottom controls.
        // Do not attach the software transform or its HUD to that surface.
        if (!supportsPreviewOverlay()) return;
        try {
            HookReflection.findAndHookMethod(TextureView.class, "onAttachedToWindow", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sCameraActive && param.thisObject instanceof View) {
                        considerPreviewView((View) param.thisObject);
                    }
                }
            });
            HookReflection.findAndHookMethod(SurfaceView.class, "onAttachedToWindow", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sCameraActive && param.thisObject instanceof View) {
                        considerPreviewView((View) param.thisObject);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static boolean supportsPreviewOverlay() {
        return !MOTO_CAMERA_PACKAGE.equals(sPkgName);
    }

    private static void considerPreviewView(final View v) {
        if (v == null) return;
        v.post(new Runnable() {
            @Override
            public void run() {
                if (sCameraActive && v.isAttachedToWindow() && v.getWidth() >= 240 && v.getHeight() >= 240) {
                    PreviewStabilizerOverlay.get().attachPreviewView(v);
                }
            }
        });
    }

    private static synchronized void connectRemoteConfig() {
        try {
            if (remotePrefs == null) {
                SharedPreferences preferences = HookBridge.framework()
                        .getRemotePreferences(StabConfig.PREFS_NAME);
                preferences.registerOnSharedPreferenceChangeListener(CONFIG_LISTENER);
                remotePrefs = preferences;
            }
            refreshConfig(remotePrefs);
        } catch (RuntimeException failure) {
            Log.w(TAG, "LSPosed camera settings unavailable", failure);
        }
    }

    private static synchronized void refreshConfig(SharedPreferences preferences) {
        try {
            StabConfig current = StabConfig.fromJson(preferences.getString(StabConfig.KEY_JSON, null));
            sConfig = current;
            if (supportsPreviewOverlay()) {
                PreviewStabilizerOverlay.get().updateConfig(current);
            }
        } catch (RuntimeException failure) {
            Log.w(TAG, "Could not read LSPosed camera settings", failure);
        }
    }

    private static void ensureAppInitialized(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (app != null) sAppContext = app;
        else if (sAppContext == null) sAppContext = ctx;

        if (sIpcRegistered || sAppContext == null) return;
        synchronized (CameraStabHook.class) {
            if (sIpcRegistered) return;
            sIpcRegistered = true;
            connectRemoteConfig();
            BroadcastReceiver rx = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || intent.getAction() == null) return;
                    String act = intent.getAction();
                    if (StabConfig.ACTION_PING.equals(act)) {
                        connectRemoteConfig();
                        sendPong(context);
                    }
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(StabConfig.ACTION_PING);
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    sAppContext.registerReceiver(rx, filter, Context.RECEIVER_EXPORTED);
                } else {
                    sAppContext.registerReceiver(rx, filter);
                }
            } catch (Throwable t) {
                Log.w(TAG, "registerReceiver failed: " + t.getMessage());
            }
        }
    }

    private static void sendPong(Context ctx) {
        if (ctx == null) return;
        try {
            GyroStabilizerEngine gyro = GyroStabilizerEngine.get();
            Intent pong = new Intent(StabConfig.ACTION_PONG);
            pong.setPackage(StabConfig.MODULE_PKG);
            pong.putExtra("pkg", sPkgName);
            pong.putExtra(StabConfig.KEY_JSON, sConfig.toJson());
            pong.putExtra("lastApiUsed", sLastApiUsed);
            pong.putExtra("hwEisCount", sHwEisCount.get());
            pong.putExtra("sessionParamCount", sSessionParamCount.get());
            pong.putExtra("mfnrCount", sMfnrCount.get());
            pong.putExtra("fastShutterCount", sFastShutterCount.get());
            pong.putExtra("steadyShutterCount", gyro.steadyShutterCount);
            pong.putExtra("steadyDelayedCount", gyro.steadyDelayedCount);
            pong.putExtra("avgWaitMs", gyro.steadyDelayedCount > 0
                    ? (gyro.totalSteadyWaitMs / gyro.steadyDelayedCount) : 0L);
            pong.putExtra("cameraActive", sCameraActive);
            pong.putExtra("previewAttached", PreviewStabilizerOverlay.get().isViewAttached());
            pong.putExtra("lastEvent", sLastEvent);
            ctx.sendBroadcast(pong);
        } catch (Throwable ignored) {}
    }

    private static void updateDisplayRotation(Context ctx) {
        if (ctx == null) return;
        try {
            int rot = Surface.ROTATION_0;
            if (ctx instanceof Activity && Build.VERSION.SDK_INT >= 30) {
                Display d = ((Activity) ctx).getDisplay();
                if (d != null) rot = d.getRotation();
            }
            GyroStabilizerEngine.get().setCameraGeometry(sLastIsFront, rot);
        } catch (Throwable ignored) {}
    }

    private static void onCameraOpened(boolean isFront, String apiDesc) {
        sCameraActive = true;
        sLastIsFront = isFront;
        sLastApiUsed = apiDesc;
        connectRemoteConfig();
        Context ctx = sAppContext;
        if (ctx != null && sConfig.enabled) {
            boolean blockedOverlay = PreviewStabilizerOverlay.get().isOverlayBlockedContext(ctx);
            GyroStabilizerEngine.get().setCameraGeometry(isFront, Surface.ROTATION_0);
            GyroStabilizerEngine.get().acquire(ctx);
            if (supportsPreviewOverlay() && !blockedOverlay) {
                PreviewStabilizerOverlay.get().start(sConfig);
            } else {
                PreviewStabilizerOverlay.get().stop();
            }
        }
        recordEvent("相机开启 (" + apiDesc + (isFront ? " 前置" : " 后置") + ")");
    }

    private static void onCameraClosed(String apiDesc) {
        sCameraActive = false;
        GyroStabilizerEngine.get().release();
        PreviewStabilizerOverlay.get().stop();
        recordEvent("相机关闭 (" + apiDesc + ")");
    }

    // ==================== Camera1 Hooks (android.hardware.Camera) ====================
    @SuppressWarnings("deprecation")
    private void hookCamera1() {
        try {
            HookBridge.hookAllMethods(Camera.class, "open", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getResult() == null) return;
                    int camId = 0;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Integer) {
                        camId = (Integer) param.args[0];
                    }
                    sLastCamera1Id = camId;
                    boolean front = false;
                    try {
                        Camera.CameraInfo info = new Camera.CameraInfo();
                        Camera.getCameraInfo(camId, info);
                        front = (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT);
                    } catch (Throwable ignored) {}
                    onCameraOpened(front, "Camera1 #" + camId);
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "setPreviewTexture", SurfaceTexture.class, new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof SurfaceTexture) {
                        PreviewStabilizerOverlay.get().recordCamera1PreviewTexture((SurfaceTexture) param.args[0]);
                    }
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "setPreviewDisplay", SurfaceHolder.class, new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof SurfaceHolder) {
                        PreviewStabilizerOverlay.get().recordCamera1PreviewHolder((SurfaceHolder) param.args[0]);
                    }
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "startPreview", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!sCameraActive) {
                        onCameraOpened(sLastIsFront, "Camera1 #" + sLastCamera1Id);
                    } else if (sConfig.enabled && supportsPreviewOverlay()
                            && !PreviewStabilizerOverlay.get().isOverlayBlockedContext(sAppContext)) {
                        PreviewStabilizerOverlay.get().start(sConfig);
                    }
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "release", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    onCameraClosed("Camera1");
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "setParameters", Camera.Parameters.class, new HookCallback() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    StabConfig c = sConfig;
                    if (!c.enabled || param.args == null || !(param.args[0] instanceof Camera.Parameters)) return;
                    Camera.Parameters p = (Camera.Parameters) param.args[0];
                    try {
                        param.setObjectExtra("origFlat", p.flatten());
                    } catch (Throwable ignored) {}
                    applyCamera1Stabilization(p, c);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.getThrowable() == null) return;
                    Object origFlat = param.getObjectExtra("origFlat");
                    if (!(origFlat instanceof String) || param.args == null || !(param.args[0] instanceof Camera.Parameters)) return;
                    try {
                        Camera.Parameters p = (Camera.Parameters) param.args[0];
                        p.unflatten((String) origFlat);
                        HookBridge.invokeOriginalMethod(param.method, param.thisObject, param.args);
                        param.setResult(null);
                        Log.w(TAG, "Camera1 setParameters rejected injected params; safely rolled back");
                    } catch (Throwable ignored) {}
                }
            });

            HookReflection.findAndHookMethod(Camera.class, "takePicture",
                    Camera.ShutterCallback.class,
                    Camera.PictureCallback.class,
                    Camera.PictureCallback.class,
                    Camera.PictureCallback.class,
                    new HookCallback() {
                        @Override
                        protected void beforeHookedMethod(final MethodHookParam param) {
                            StabConfig c = sConfig;
                            if (!c.enabled || !c.steadyShutterEnabled) return;
                            if (PreviewStabilizerOverlay.get().isOverlayBlockedContext(sAppContext)) return;
                            if (Boolean.TRUE.equals(sInTakePictureBypass.get())) return;

                            final GyroStabilizerEngine gyro = GyroStabilizerEngine.get();
                            if (!gyro.isRunning()) return;

                            Looper looper = Looper.myLooper();
                            if (looper != null) {
                                param.setResult(null);
                                Handler h = new Handler(looper);
                                gyro.runWhenSteadyAsync(h, c.steadyThresholdRadPerSec(), c.steadyMaxWaitMs, new Runnable() {
                                    @Override
                                    public void run() {
                                        PreviewStabilizerOverlay.get().flashShutterCapture(
                                                gyro.lastWaitMs, gyro.lastPeakDps, gyro.lastReleaseDps);
                                        recordEvent(String.format(Locale.US,
                                                "Camera1 稳手快门 避抖 %dms (%.0f→%.0f°/s)",
                                                gyro.lastWaitMs, gyro.lastPeakDps, gyro.lastReleaseDps));
                                        sInTakePictureBypass.set(Boolean.TRUE);
                                        try {
                                            HookBridge.invokeOriginalMethod(param.method, param.thisObject, param.args);
                                        } catch (Throwable t) {
                                            Log.w(TAG, "Camera1 takePicture invoke failed: " + t.getMessage());
                                        } finally {
                                            sInTakePictureBypass.set(Boolean.FALSE);
                                        }
                                    }
                                });
                            } else {
                                long waited = gyro.waitUntilSteadySync(c.steadyThresholdRadPerSec(), c.steadyMaxWaitMs);
                                PreviewStabilizerOverlay.get().flashShutterCapture(waited, gyro.lastPeakDps, gyro.lastReleaseDps);
                                recordEvent(String.format(Locale.US,
                                        "Camera1 稳手快门(同步) 避抖 %dms (%.0f→%.0f°/s)",
                                        waited, gyro.lastPeakDps, gyro.lastReleaseDps));
                            }
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "hookCamera1 failed", t);
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyCamera1Stabilization(Camera.Parameters p, StabConfig c) {
        try {
            if (c.hwEisEnabled && p.isVideoStabilizationSupported()) {
                if (!p.getVideoStabilization()) {
                    p.setVideoStabilization(true);
                    sHwEisCount.incrementAndGet();
                }
            }

            if (c.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                List<int[]> fpsList = p.getSupportedPreviewFpsRange();
                if (fpsList != null && !fpsList.isEmpty()) {
                    int[] best = pickCamera1FastFps(fpsList, c.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG);
                    if (best != null) {
                        int[] cur = new int[2];
                        p.getPreviewFpsRange(cur);
                        if (cur[0] < best[0]) {
                            p.setPreviewFpsRange(best[0], best[1]);
                            sFastShutterCount.incrementAndGet();
                        }
                    }
                }
                if (c.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG) {
                    List<String> scenes = p.getSupportedSceneModes();
                    String curScene = p.getSceneMode();
                    if (scenes != null && (curScene == null || Camera.Parameters.SCENE_MODE_AUTO.equals(curScene))) {
                        if (scenes.contains(Camera.Parameters.SCENE_MODE_ACTION)) {
                            p.setSceneMode(Camera.Parameters.SCENE_MODE_ACTION);
                        } else if (scenes.contains(Camera.Parameters.SCENE_MODE_SPORTS)) {
                            p.setSceneMode(Camera.Parameters.SCENE_MODE_SPORTS);
                        }
                    }
                }
            }

            if (c.hwMfnrZslEnabled) {
                String recHint = p.get("recording-hint");
                boolean isRec = "true".equalsIgnoreCase(recHint);
                List<String> afModes = p.getSupportedFocusModes();
                String curAf = p.getFocusMode();
                if (afModes != null && Camera.Parameters.FOCUS_MODE_AUTO.equals(curAf)) {
                    if (!isRec && afModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                        p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                    } else if (isRec && afModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                        p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
                    }
                }
                if (p.getJpegQuality() < 95) {
                    p.setJpegQuality(95);
                }
                sMfnrCount.incrementAndGet();
            }
        } catch (Throwable t) {
            Log.d(TAG, "applyCamera1Stabilization note: " + t.getMessage());
        }
    }

    private static int[] pickCamera1FastFps(List<int[]> list, boolean prefer30) {
        int[] r3030 = null;
        int[] r2430 = null;
        int[] r2424 = null;
        int[] bestHigh = null;
        for (int[] r : list) {
            if (r == null || r.length < 2) continue;
            int mn = r[0], mx = r[1];
            if (mn == 30000 && mx == 30000) r3030 = r;
            else if (mn == 24000 && mx == 30000) r2430 = r;
            else if (mn == 24000 && mx == 24000) r2424 = r;
            if (mx == 30000 && mn >= 20000) {
                if (bestHigh == null || mn > bestHigh[0]) bestHigh = r;
            }
        }
        if (prefer30) {
            if (r3030 != null) return r3030;
            if (r2430 != null) return r2430;
        } else {
            if (r2430 != null) return r2430;
            if (r3030 != null) return r3030;
        }
        return r2424 != null ? r2424 : bestHigh;
    }

    // ==================== Camera2 Hooks (android.hardware.camera2.*) ====================
    private void hookCamera2(ClassLoader cl) {
        try {
            HookBridge.hookAllMethods(CameraManager.class, "openCamera", new HookCallback() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof String)) return;
                    String camId = (String) param.args[0];
                    sLastCamera2Id = camId;
                    CameraCaps caps = getOrLoadCamera2Caps((CameraManager) param.thisObject, camId);
                    onCameraOpened(caps != null && caps.isFront, "Camera2 #" + camId);
                }
            });

            Class<?> camDevImplCls = HookReflection.findClass("android.hardware.camera2.impl.CameraDeviceImpl", cl);

            HookReflection.findAndHookMethod(camDevImplCls, "close", new HookCallback() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    onCameraClosed("Camera2");
                }
            });

            HookBridge.hookAllMethods(camDevImplCls, "createCaptureSessionInternal", new HookCallback() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    StabConfig c = sConfig;
                    if (!c.enabled || param.args == null || !(param.method instanceof Method)) return;
                    if (!(param.thisObject instanceof CameraDevice)) return;

                    // Record Camera2 output surfaces so PreviewStabilizerOverlay only transforms camera preview surfaces
                    recordCamera2OutputsFromArgs(param.args);

                    if (!c.hwEisEnabled && !c.hwMfnrZslEnabled && c.fastShutterMode == StabConfig.FAST_SHUTTER_OFF) return;

                    Class<?>[] pTypes = ((Method) param.method).getParameterTypes();
                    int sessionParamIdx = -1;
                    int opModeIdx = -1;
                    InputConfiguration inputCfg = null;
                    for (int i = 0; i < pTypes.length && i < param.args.length; i++) {
                        if (pTypes[i] == InputConfiguration.class && param.args[i] instanceof InputConfiguration) {
                            inputCfg = (InputConfiguration) param.args[i];
                        } else if (pTypes[i] == CaptureRequest.class) {
                            sessionParamIdx = i;
                        } else if (pTypes[i] == int.class && opModeIdx < 0) {
                            opModeIdx = i;
                        }
                    }
                    if (sessionParamIdx < 0) return;
                    int opMode = (opModeIdx >= 0 && param.args[opModeIdx] instanceof Integer)
                            ? (Integer) param.args[opModeIdx] : SessionConfiguration.SESSION_REGULAR;
                    if (inputCfg != null || opMode != SessionConfiguration.SESSION_REGULAR) return;

                    CameraDevice dev = (CameraDevice) param.thisObject;
                    String camId = dev.getId();
                    sLastCamera2Id = camId;
                    CameraCaps caps = sCapsCache.get(camId);
                    if (caps == null && sAppContext != null) {
                        CameraManager cm = (CameraManager) sAppContext.getSystemService(Context.CAMERA_SERVICE);
                        caps = getOrLoadCamera2Caps(cm, camId);
                    }
                    if (caps == null) return;

                    CaptureRequest origParams = (param.args[sessionParamIdx] instanceof CaptureRequest)
                            ? (CaptureRequest) param.args[sessionParamIdx] : null;
                    CaptureRequest enriched = buildEnrichedSessionParams(dev, origParams, caps, c);
                    if (enriched != null) {
                        param.args[sessionParamIdx] = enriched;
                        sSessionParamCount.incrementAndGet();
                        recordEvent("Camera2 Session 注入防抖参数 (cam=" + camId
                                + ", vstab=" + c.hwEisEnabled
                                + ", mfnr=" + (c.hwMfnrZslEnabled && caps.supportsMfnrSessionKey) + ")");
                    }
                }
            });

            HookReflection.findAndHookMethod(CaptureRequest.Builder.class, "build", new HookCallback() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(sInSessionBuildBypass.get())) return;
                    StabConfig c = sConfig;
                    if (!c.enabled) return;
                    if (!(param.thisObject instanceof CaptureRequest.Builder)) return;
                    CaptureRequest.Builder builder = (CaptureRequest.Builder) param.thisObject;
                    String camId = resolveBuilderCameraId(builder);
                    CameraCaps caps = sCapsCache.get(camId);
                    if (caps == null && sAppContext != null) {
                        CameraManager cm = (CameraManager) sAppContext.getSystemService(Context.CAMERA_SERVICE);
                        caps = getOrLoadCamera2Caps(cm, camId);
                    }
                    if (caps == null) return;
                    applyCamera2RequestStabilization(builder, caps, c);
                }
            });

            HookBridge.hookAllMethods(camDevImplCls, "submitCaptureRequest", new HookCallback() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    StabConfig c = sConfig;
                    if (!c.enabled || !c.steadyShutterEnabled) return;
                    if (PreviewStabilizerOverlay.get().isOverlayBlockedContext(sAppContext)) return;
                    if (param.args == null || param.args.length < 4) return;
                    boolean repeating = (param.args[3] instanceof Boolean) && (Boolean) param.args[3];
                    if (repeating) return;
                    if (!(param.args[0] instanceof List)) return;

                    List<?> reqs = (List<?>) param.args[0];
                    boolean isStillCapture = false;
                    for (Object obj : reqs) {
                        if (obj instanceof CaptureRequest) {
                            Integer intent = ((CaptureRequest) obj).get(CaptureRequest.CONTROL_CAPTURE_INTENT);
                            if (intent != null && (intent == CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE
                                    || intent == CaptureRequest.CONTROL_CAPTURE_INTENT_ZERO_SHUTTER_LAG
                                    || intent == CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_SNAPSHOT)) {
                                isStillCapture = true;
                                break;
                            }
                        }
                    }
                    if (!isStillCapture) return;

                    GyroStabilizerEngine gyro = GyroStabilizerEngine.get();
                    if (!gyro.isRunning()) return;

                    boolean isMain = (Looper.myLooper() == Looper.getMainLooper());
                    int maxWait = isMain ? Math.min(120, c.steadyMaxWaitMs) : c.steadyMaxWaitMs;
                    long waited = gyro.waitUntilSteadySync(c.steadyThresholdRadPerSec(), maxWait);
                    PreviewStabilizerOverlay.get().flashShutterCapture(waited, gyro.lastPeakDps, gyro.lastReleaseDps);
                    recordEvent(String.format(Locale.US,
                            "Camera2 稳手快门 避抖 %dms (%.0f→%.0f°/s)",
                            waited, gyro.lastPeakDps, gyro.lastReleaseDps));
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "hookCamera2 failed", t);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CaptureRequest buildEnrichedSessionParams(
            CameraDevice dev, CaptureRequest orig, CameraCaps caps, StabConfig c) {
        sInSessionBuildBypass.set(Boolean.TRUE);
        try {
            CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            if (orig != null) {
                for (CaptureRequest.Key key : orig.getKeys()) {
                    try {
                        Object val = orig.get(key);
                        if (val != null) b.set(key, val);
                    } catch (Throwable ignored) {}
                }
            }
            if (c.hwEisEnabled && caps.supportsVstabSessionKey) {
                if (caps.supportsOis) {
                    b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
                } else if (caps.supportsPreviewEis) {
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, VIDEO_STAB_MODE_PREVIEW);
                } else if (caps.supportsVideoEis) {
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, VIDEO_STAB_MODE_ON);
                }
            }
            if (c.hwMfnrZslEnabled && caps.supportsMfnrSessionKey) {
                CaptureRequest.Key mfnrKey = caps.mfnrSessionKey != null ? caps.mfnrSessionKey : getMfnrKey();
                if (mfnrKey != null) {
                    b.set(mfnrKey, Integer.valueOf(1));
                    sMfnrCount.incrementAndGet();
                }
            }
            if (c.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                Range<Integer> targetFps = (c.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG)
                        ? caps.strongFastFps : caps.balancedFastFps;
                if (targetFps != null) {
                    b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, targetFps);
                }
            }
            return b.build();
        } catch (Throwable t) {
            Log.d(TAG, "buildEnrichedSessionParams skipped: " + t.getMessage());
            return null;
        } finally {
            sInSessionBuildBypass.set(Boolean.FALSE);
        }
    }

    private static void applyCamera2RequestStabilization(CaptureRequest.Builder b, CameraCaps caps, StabConfig c) {
        try {
            Integer intent = b.get(CaptureRequest.CONTROL_CAPTURE_INTENT);
            Integer aeMode = b.get(CaptureRequest.CONTROL_AE_MODE);
            boolean isManual = (intent != null && intent == CaptureRequest.CONTROL_CAPTURE_INTENT_MANUAL)
                    || (aeMode != null && aeMode == CaptureRequest.CONTROL_AE_MODE_OFF);
            boolean isStill = (intent != null && (intent == CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE
                    || intent == CaptureRequest.CONTROL_CAPTURE_INTENT_ZERO_SHUTTER_LAG));

            if (c.hwEisEnabled) {
                if (caps.supportsOis) {
                    b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
                    sHwEisCount.incrementAndGet();
                } else if (caps.supportsPreviewEis) {
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, VIDEO_STAB_MODE_PREVIEW);
                    sHwEisCount.incrementAndGet();
                } else if (caps.supportsVideoEis) {
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, VIDEO_STAB_MODE_ON);
                    sHwEisCount.incrementAndGet();
                }
            }

            if (!isManual && c.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                Range<Integer> targetFps = (c.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG)
                        ? caps.strongFastFps : caps.balancedFastFps;
                if (targetFps != null) {
                    Range<Integer> curFps = b.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE);
                    if (curFps == null || curFps.getLower() < targetFps.getLower()) {
                        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, targetFps);
                        sFastShutterCount.incrementAndGet();
                    }
                }
                if (c.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG) {
                    Integer curMode = b.get(CaptureRequest.CONTROL_MODE);
                    Integer curScene = b.get(CaptureRequest.CONTROL_SCENE_MODE);
                    if ((curMode == null || curMode == CaptureRequest.CONTROL_MODE_AUTO)
                            && (curScene == null || curScene == CaptureRequest.CONTROL_SCENE_MODE_DISABLED)) {
                        if (caps.supportsActionScene) {
                            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
                            b.set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_ACTION);
                        } else if (caps.supportsSportsScene) {
                            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
                            b.set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_SPORTS);
                        }
                    }
                }
            }

            if (c.hwMfnrZslEnabled && !isManual) {
                Integer afMode = b.get(CaptureRequest.CONTROL_AF_MODE);
                if (caps.supportsContinuousPictureAf
                        && (afMode == null || afMode == CaptureRequest.CONTROL_AF_MODE_AUTO)
                        && (intent == null || intent == CaptureRequest.CONTROL_CAPTURE_INTENT_PREVIEW || isStill)) {
                    b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                }
                if (isStill) {
                    try {
                        b.set(CaptureRequest.CONTROL_ENABLE_ZSL, Boolean.TRUE);
                    } catch (Throwable ignored) {}
                    if (caps.supportsHighQualityEdge) {
                        b.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY);
                    }
                    if (caps.supportsHighQualityNr) {
                        b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
                    }
                    sMfnrCount.incrementAndGet();
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "applyCamera2RequestStabilization note: " + t.getMessage());
        }
    }

    private static String resolveBuilderCameraId(CaptureRequest.Builder b) {
        try {
            Object req = HookReflection.getObjectField(b, "mRequest");
            if (req != null) {
                Object id = HookReflection.getObjectField(req, "mLogicalCameraId");
                if (id instanceof String && !((String) id).isEmpty()) return (String) id;
            }
        } catch (Throwable ignored) {}
        return sLastCamera2Id != null ? sLastCamera2Id : "0";
    }

    private static CameraCaps getOrLoadCamera2Caps(CameraManager cm, String camId) {
        if (camId == null) camId = "0";
        CameraCaps cached = sCapsCache.get(camId);
        if (cached != null) return cached;
        if (cm == null) return null;
        try {
            CameraCharacteristics cc = cm.getCameraCharacteristics(camId);
            CameraCaps caps = parseCameraCaps(cc);
            sCapsCache.put(camId, caps);
            return caps;
        } catch (Throwable t) {
            Log.d(TAG, "getCameraCharacteristics(" + camId + ") failed: " + t.getMessage());
            return null;
        }
    }

    private static CameraCaps parseCameraCaps(CameraCharacteristics cc) {
        CameraCaps caps = new CameraCaps();
        Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
        caps.isFront = (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT);

        int[] ois = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        if (ois != null) {
            for (int v : ois) if (v == CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON) caps.supportsOis = true;
        }
        int[] eis = cc.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        if (eis != null) {
            for (int v : eis) {
                if (v == VIDEO_STAB_MODE_ON) caps.supportsVideoEis = true;
                if (v == VIDEO_STAB_MODE_PREVIEW) caps.supportsPreviewEis = true;
            }
        }
        int[] scenes = cc.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES);
        if (scenes != null) {
            for (int v : scenes) {
                if (v == CaptureRequest.CONTROL_SCENE_MODE_ACTION) caps.supportsActionScene = true;
                if (v == CaptureRequest.CONTROL_SCENE_MODE_SPORTS) caps.supportsSportsScene = true;
            }
        }
        int[] afs = cc.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (afs != null) {
            for (int v : afs) if (v == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) caps.supportsContinuousPictureAf = true;
        }
        int[] edges = cc.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES);
        if (edges != null) {
            for (int v : edges) if (v == CaptureRequest.EDGE_MODE_HIGH_QUALITY) caps.supportsHighQualityEdge = true;
        }
        int[] nrs = cc.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES);
        if (nrs != null) {
            for (int v : nrs) if (v == CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY) caps.supportsHighQualityNr = true;
        }

        try {
            List<CaptureRequest.Key<?>> skeys = cc.getAvailableSessionKeys();
            if (skeys != null) {
                for (CaptureRequest.Key<?> k : skeys) {
                    if (k == null) continue;
                    String name = k.getName();
                    if (KEY_QTI_ENABLE_MFNR.equals(name)) {
                        caps.supportsMfnrSessionKey = true;
                        caps.mfnrSessionKey = k;
                    }
                    if ("android.control.videoStabilizationMode".equals(name)) caps.supportsVstabSessionKey = true;
                }
            }
        } catch (Throwable ignored) {}

        Range<Integer>[] fpsRanges = cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (fpsRanges != null) {
            Range<Integer> r3030 = null, r2430 = null, r2424 = null, best30 = null;
            for (Range<Integer> r : fpsRanges) {
                if (r == null) continue;
                int mn = r.getLower(), mx = r.getUpper();
                if (mn == 30 && mx == 30) r3030 = r;
                else if (mn == 24 && mx == 30) r2430 = r;
                else if (mn == 24 && mx == 24) r2424 = r;
                if (mx == 30 && mn >= 20) {
                    if (best30 == null || mn > best30.getLower()) best30 = r;
                }
            }
            caps.balancedFastFps = r2430 != null ? r2430 : (r3030 != null ? r3030 : (r2424 != null ? r2424 : best30));
            caps.strongFastFps = r3030 != null ? r3030 : (r2430 != null ? r2430 : best30);
        }
        return caps;
    }

    @SuppressWarnings("unchecked")
    public static CaptureRequest.Key<Integer> getMfnrKey() {
        if (sMfnrKeyResolved) return sMfnrKey;
        sMfnrKeyResolved = true;
        try {
            Constructor<?> ctor = CaptureRequest.Key.class.getDeclaredConstructor(String.class, Class.class);
            ctor.setAccessible(true);
            sMfnrKey = (CaptureRequest.Key<Integer>) ctor.newInstance(KEY_QTI_ENABLE_MFNR, Integer.class);
        } catch (Throwable t) {
            Log.d(TAG, "getMfnrKey unavailable: " + t.getMessage());
        }
        return sMfnrKey;
    }

    private static void recordCamera2OutputsFromArgs(Object[] args) {
        if (args == null) return;
        try {
            List<Surface> out = new ArrayList<Surface>();
            for (Object a : args) {
                if (a instanceof List) {
                    for (Object item : (List<?>) a) {
                        if (item instanceof Surface) {
                            out.add((Surface) item);
                        } else if (item instanceof OutputConfiguration) {
                            List<Surface> cfgSurfaces = ((OutputConfiguration) item).getSurfaces();
                            if (cfgSurfaces != null) out.addAll(cfgSurfaces);
                        }
                    }
                }
            }
            if (!out.isEmpty()) {
                PreviewStabilizerOverlay.get().recordCamera2OutputSurfaces(out);
            }
        } catch (Throwable ignored) {}
    }

    private static void recordEvent(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        sLastEvent = ts + " " + msg;
    }
}
