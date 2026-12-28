package com.mario.myuienhance.camstab;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * myui系统增强 - 内置实时 Camera2 相机防抖对比测试台
 */
public final class CameraTestActivity extends Activity {
    private static final String TAG = "MYUI-CamStab-Test";
    private static final int REQ_CAMERA_PERM = 701;

    private StabConfig config;
    private boolean stabActive = true;

    private TextureView textureView;
    private FrameLayout previewWrap;
    private TextView telemetryView;
    private TextView captureResultView;
    private Button toggleBtn;
    private Button shutterBtn;

    private HandlerThread camThread;
    private Handler camHandler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader jpegReader;
    private Size previewSize = new Size(1920, 1080);

    private volatile long lastExposureNs = 0L;
    private volatile int lastIso = 0;
    private volatile int lastVstabApplied = 0;
    private volatile boolean sessionUsesHwEis = false;
    private volatile boolean sessionUsesMfnr = false;

    private final Runnable telemetryTicker = new Runnable() {
        @Override
        public void run() {
            updateTelemetryUi();
            mainHandler.postDelayed(this, 120L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = StabConfig.loadFromApp(this);
        stabActive = config.enabled;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        previewWrap = new FrameLayout(this);
        previewWrap.setClipChildren(true);
        textureView = new TextureView(this);
        previewWrap.addView(textureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(previewWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setPadding(dp(14), dp(42), dp(14), dp(12));
        topBar.setBackgroundColor(0x990B1220);

        TextView title = new TextView(this);
        title.setText("实时防抖对比测试台 (Camera2 后置主摄)");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(title);

        telemetryView = new TextView(this);
        telemetryView.setText("正在初始化相机与 200Hz 陀螺仪...");
        telemetryView.setTextColor(0xFFCBD5E1);
        telemetryView.setTextSize(12f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(4);
        topBar.addView(telemetryView, tlp);

        captureResultView = new TextView(this);
        captureResultView.setText("提示：手持轻晃手机，点下方按钮对比「防抖开 / 关」的预览稳定性与快门速度");
        captureResultView.setTextColor(0xFF7DD3FC);
        captureResultView.setTextSize(12f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(4);
        topBar.addView(captureResultView, clp);

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(dp(16), dp(14), dp(16), dp(34));
        bottomBar.setBackgroundColor(0xAA0B1220);

        toggleBtn = makeActionBtn("防抖：已开启", 0xFF059669);
        toggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stabActive = !stabActive;
                updateToggleBtnUi();
                restartSessionWithCurrentMode();
            }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b1.rightMargin = dp(10);
        bottomBar.addView(toggleBtn, b1);

        shutterBtn = makeActionBtn("测试稳手拍照", 0xFF0284C7);
        shutterBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                captureTestPhoto();
            }
        });
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b2.rightMargin = dp(10);
        bottomBar.addView(shutterBtn, b2);

        Button closeBtn = makeActionBtn("返回", 0xFF334155);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        bottomBar.addView(closeBtn, new LinearLayout.LayoutParams(dp(74), dp(46)));

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        root.addView(bottomBar, botLp);

        setContentView(root);
        updateToggleBtnUi();

        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                configureAspectMatrix(width, height);
                openCameraIfPermitted();
            }
            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                configureAspectMatrix(width, height);
            }
            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { return true; }
            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        startCamThread();
        GyroStabilizerEngine.get().setCameraGeometry(false, Surface.ROTATION_0);
        GyroStabilizerEngine.get().acquire(this);
        PreviewStabilizerOverlay.get().setCurrentActivity(this);
        PreviewStabilizerOverlay.get().attachPreviewView(textureView);
        applyOverlayMode();
        mainHandler.post(telemetryTicker);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.CAMERA }, REQ_CAMERA_PERM);
        } else if (textureView.isAvailable()) {
            openCameraIfPermitted();
        }
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(telemetryTicker);
        PreviewStabilizerOverlay.get().stop();
        GyroStabilizerEngine.get().release();
        closeCamera();
        stopCamThread();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAMERA_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (textureView.isAvailable()) openCameraIfPermitted();
            } else {
                Toast.makeText(this, "需要相机权限才能运行实时防抖对比测试台", Toast.LENGTH_LONG).show();
                finish();
            }
        }
    }

    private void startCamThread() {
        if (camThread != null && camThread.isAlive()) return;
        camThread = new HandlerThread("MYUI-CamStab-Test");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
    }

    private void stopCamThread() {
        if (camThread != null) {
            camThread.quitSafely();
            try { camThread.join(500); } catch (InterruptedException ignored) {}
            camThread = null;
            camHandler = null;
        }
    }

    private void applyOverlayMode() {
        StabConfig live = StabConfig.fromJson(config.toJson());
        live.enabled = stabActive;
        live.showHudIndicator = false;
        if (stabActive) {
            PreviewStabilizerOverlay.get().start(live);
        } else {
            PreviewStabilizerOverlay.get().updateConfig(live);
        }
    }

    private void updateToggleBtnUi() {
        GradientDrawable bg = (GradientDrawable) toggleBtn.getBackground();
        if (stabActive) {
            toggleBtn.setText("防抖：已开启 ✓");
            bg.setColor(0xFF059669);
        } else {
            toggleBtn.setText("防抖：已关闭 (原生)");
            bg.setColor(0xFFDC2626);
        }
    }

    private void openCameraIfPermitted() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        if (cameraDevice != null) return;
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics("0");
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
                if (sizes != null) {
                    for (Size s : sizes) {
                        if (s.getWidth() == 1920 && s.getHeight() == 1080) {
                            previewSize = s;
                            break;
                        }
                    }
                }
            }
            jpegReader = ImageReader.newInstance(1920, 1440, ImageFormat.JPEG, 2);
            jpegReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image img = null;
                    try {
                        img = reader.acquireLatestImage();
                        if (img == null) return;
                        ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        byte[] bytes = new byte[buf.remaining()];
                        buf.get(bytes);
                        final double sharp = computeSharpnessScore(bytes);
                        final long expNs = lastExposureNs;
                        final int iso = lastIso;
                        final long waited = GyroStabilizerEngine.get().lastWaitMs;
                        final float peakDps = GyroStabilizerEngine.get().lastPeakDps;
                        final float relDps = GyroStabilizerEngine.get().lastReleaseDps;
                        final boolean wasStab = stabActive;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                String expStr = expNs > 0 ? String.format(Locale.US, "1/%.0fs", 1e9 / expNs) : "--";
                                captureResultView.setText(String.format(Locale.US,
                                        "【%s】锐度评分: %.1f | 快门 %s ISO %d | 稳手避抖 %dms (%.0f→%.0f°/s)",
                                        wasStab ? "防抖开" : "防抖关", sharp, expStr, iso, waited, peakDps, relDps));
                            }
                        });
                    } catch (Throwable t) {
                        Log.w(TAG, "onImageAvailable error", t);
                    } finally {
                        if (img != null) img.close();
                    }
                }
            }, camHandler);

            cm.openCamera("0", new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    cameraDevice = camera;
                    createPreviewSession();
                }
                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    cameraDevice = null;
                }
                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    cameraDevice = null;
                }
            }, camHandler);
        } catch (Throwable t) {
            Log.e(TAG, "openCamera failed", t);
        }
    }

    private void restartSessionWithCurrentMode() {
        applyOverlayMode();
        if (camHandler != null) {
            camHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (captureSession != null) {
                        try { captureSession.close(); } catch (Throwable ignored) {}
                        captureSession = null;
                    }
                    createPreviewSession();
                }
            });
        }
    }

    private void createPreviewSession() {
        if (cameraDevice == null || !textureView.isAvailable() || jpegReader == null) return;
        try {
            SurfaceTexture st = textureView.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            final Surface previewSurface = new Surface(st);
            final Surface jpegSurface = jpegReader.getSurface();

            CaptureRequest.Builder sessionBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            sessionUsesHwEis = false;
            sessionUsesMfnr = false;
            if (stabActive) {
                if (config.hwEisEnabled) {
                    sessionBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
                    sessionUsesHwEis = true;
                }
                if (config.hwMfnrZslEnabled) {
                    CaptureRequest.Key<?> mfnrKey = null;
                    try {
                        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
                        CameraCharacteristics cc = cm.getCameraCharacteristics("0");
                        List<CaptureRequest.Key<?>> skeys = cc.getAvailableSessionKeys();
                        if (skeys != null) {
                            for (CaptureRequest.Key<?> k : skeys) {
                                if (k != null && "org.codeaurora.qcamera3.sessionParameters.enableMFNR".equals(k.getName())) {
                                    mfnrKey = k;
                                    break;
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                    if (mfnrKey == null) mfnrKey = CameraStabHook.getMfnrKey();
                    if (mfnrKey != null) {
                        try {
                            @SuppressWarnings("unchecked")
                            CaptureRequest.Key<Integer> intKey = (CaptureRequest.Key<Integer>) mfnrKey;
                            sessionBuilder.set(intKey, 1);
                            sessionUsesMfnr = true;
                        } catch (Throwable ignored) {}
                    }
                }
                if (config.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                    Range<Integer> r = (config.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG)
                            ? new Range<Integer>(30, 30) : new Range<Integer>(24, 30);
                    sessionBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r);
                }
            } else {
                sessionBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
                sessionBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<Integer>(15, 30));
            }

            Executor exec = new Executor() {
                @Override public void execute(Runnable command) {
                    if (camHandler != null) camHandler.post(command);
                }
            };
            SessionConfiguration sc = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    Arrays.asList(new OutputConfiguration(previewSurface), new OutputConfiguration(jpegSurface)),
                    exec,
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            captureSession = session;
                            startRepeatingPreview(previewSurface);
                        }
                        @Override
                        public void onConfigureFailed(CameraCaptureSession session) {
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    Toast.makeText(CameraTestActivity.this, "会话配置失败，请重试", Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    });
            sc.setSessionParameters(sessionBuilder.build());
            cameraDevice.createCaptureSession(sc);
        } catch (Throwable t) {
            Log.e(TAG, "createPreviewSession failed", t);
        }
    }

    private void startRepeatingPreview(Surface previewSurface) {
        if (cameraDevice == null || captureSession == null) return;
        try {
            CaptureRequest.Builder b = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            if (stabActive) {
                if (config.hwEisEnabled) {
                    b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
                }
                if (config.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                    Range<Integer> r = (config.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG)
                            ? new Range<Integer>(30, 30) : new Range<Integer>(24, 30);
                    b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r);
                    if (config.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG) {
                        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
                        b.set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_ACTION);
                    }
                }
            } else {
                b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
                b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<Integer>(15, 30));
            }
            captureSession.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request, TotalCaptureResult result) {
                    Long exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
                    Integer vstab = result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE);
                    if (exp != null) lastExposureNs = exp;
                    if (iso != null) lastIso = iso;
                    if (vstab != null) lastVstabApplied = vstab;
                }
            }, camHandler);
        } catch (Throwable t) {
            Log.e(TAG, "startRepeatingPreview failed", t);
        }
    }

    private void captureTestPhoto() {
        if (cameraDevice == null || captureSession == null || jpegReader == null || camHandler == null) return;
        captureResultView.setText(stabActive && config.steadyShutterEnabled ? "正在等待稳手瞬间..." : "正在拍摄...");
        camHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (stabActive && config.steadyShutterEnabled) {
                        GyroStabilizerEngine.get().waitUntilSteadySync(
                                config.steadyThresholdRadPerSec(), config.steadyMaxWaitMs);
                    } else {
                        GyroStabilizerEngine.get().lastWaitMs = 0L;
                        GyroStabilizerEngine.get().lastPeakDps = GyroStabilizerEngine.get().getAngularSpeedDps();
                        GyroStabilizerEngine.get().lastReleaseDps = GyroStabilizerEngine.get().getInstantSpeedDps();
                    }
                    CaptureRequest.Builder b = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                    b.addTarget(jpegReader.getSurface());
                    b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
                    b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                    if (stabActive) {
                        if (config.hwEisEnabled) {
                            b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
                        }
                        if (config.hwMfnrZslEnabled) {
                            b.set(CaptureRequest.CONTROL_ENABLE_ZSL, Boolean.TRUE);
                            b.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY);
                            b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
                        }
                        if (config.fastShutterMode != StabConfig.FAST_SHUTTER_OFF) {
                            Range<Integer> r = (config.fastShutterMode == StabConfig.FAST_SHUTTER_STRONG)
                                    ? new Range<Integer>(30, 30) : new Range<Integer>(24, 30);
                            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r);
                        }
                    }
                    captureSession.capture(b.build(), null, camHandler);
                } catch (Throwable t) {
                    Log.e(TAG, "captureTestPhoto failed", t);
                }
            }
        });
    }

    private void updateTelemetryUi() {
        float dps = GyroStabilizerEngine.get().getAngularSpeedDps();
        String expStr = lastExposureNs > 0 ? String.format(Locale.US, "1/%.0fs", 1e9 / lastExposureNs) : "--";
        String steadyTag = dps <= config.steadyThresholdDps ? "稳态" : "抖动";
        telemetryView.setText(String.format(Locale.US,
                "陀螺仪: %.1f°/s (%s) | 快门: %s | ISO: %d\n"
                        + "HAL EIS回执: %s | Session MFNR: %s | 预览补偿: %s",
                dps, steadyTag, expStr, lastIso,
                lastVstabApplied > 0 ? "ON(" + lastVstabApplied + ")" : (sessionUsesHwEis ? "已请求" : "OFF"),
                sessionUsesMfnr ? "ON" : "OFF",
                (stabActive && config.previewGyroEnabled) ? (config.previewStrengthPct + "%") : "OFF"));
    }

    private void configureAspectMatrix(int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0) return;
        float viewAspect = (float) viewH / viewW;
        float camAspect = (float) previewSize.getWidth() / previewSize.getHeight();
        Matrix m = new Matrix();
        float sx = 1f, sy = 1f;
        if (viewAspect > camAspect) {
            sx = viewAspect / camAspect;
        } else {
            sy = camAspect / viewAspect;
        }
        m.setScale(sx, sy, viewW / 2f, viewH / 2f);
        textureView.setTransform(m);
    }

    private static double computeSharpnessScore(byte[] jpeg) {
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inSampleSize = 4;
        Bitmap bm = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, opt);
        if (bm == null) return 0.0;
        try {
            int w = bm.getWidth();
            int h = bm.getHeight();
            int x0 = w / 4, y0 = h / 4, cw = w / 2, ch = h / 2;
            if (cw < 4 || ch < 4) return 0.0;
            int[] px = new int[cw * ch];
            bm.getPixels(px, 0, cw, x0, y0, cw, ch);
            double sum = 0.0, sumSq = 0.0;
            int cnt = 0;
            for (int y = 1; y < ch - 1; y++) {
                int row = y * cw;
                for (int x = 1; x < cw - 1; x++) {
                    int c = luma(px[row + x]);
                    int lap = 4 * c - luma(px[row + x - 1]) - luma(px[row + x + 1])
                            - luma(px[row - cw + x]) - luma(px[row + cw + x]);
                    sum += lap;
                    sumSq += (double) lap * lap;
                    cnt++;
                }
            }
            if (cnt == 0) return 0.0;
            double mean = sum / cnt;
            return Math.sqrt(Math.max(0.0, sumSq / cnt - mean * mean));
        } finally {
            bm.recycle();
        }
    }

    private static int luma(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (r * 77 + g * 150 + b * 29) >> 8;
    }

    private void closeCamera() {
        if (captureSession != null) {
            try { captureSession.close(); } catch (Throwable ignored) {}
            captureSession = null;
        }
        if (cameraDevice != null) {
            try { cameraDevice.close(); } catch (Throwable ignored) {}
            cameraDevice = null;
        }
        if (jpegReader != null) {
            try { jpegReader.close(); } catch (Throwable ignored) {}
            jpegReader = null;
        }
    }

    private Button makeActionBtn(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(12));
        gd.setColor(color);
        b.setBackground(gd);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
