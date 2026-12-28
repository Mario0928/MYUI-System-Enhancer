package com.mario.myuienhance.camstab;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

/**
 * 200Hz 硬件陀螺仪实时防抖与「稳手快门」核心引擎
 * 仅在相机打开期间注册 Sensor（refcount 计数），相机关闭立即注销，零待机耗电。
 */
public final class GyroStabilizerEngine implements SensorEventListener {
    private static final String TAG = "MYUI-CamStab-Gyro";
    private static final float RAD_TO_DEG = (float) (180.0 / Math.PI);

    private static final float SPRING_TAU_SEC = 0.19f;
    private static final float ROLL_TAU_SEC = 0.14f;
    private static final float ROLL_GAIN = 0.32f;

    private static volatile GyroStabilizerEngine sInstance;

    private final Object stateLock = new Object();
    private SensorManager sensorManager;
    private Sensor gyroSensor;
    private HandlerThread sensorThread;
    private Handler sensorHandler;

    private int activeRefCount = 0;
    private boolean registered = false;

    private long lastEventNs = 0L;
    private volatile float instOmegaRad = 0f;
    private volatile float smoothOmegaRad = 0f;
    private volatile float recentPeakRad = 0f;
    private long recentPeakTimeMs = 0L;

    private float compAngleX = 0f;
    private float compAngleY = 0f;
    private float compAngleRoll = 0f;

    private volatile boolean isFrontCamera = false;
    private volatile int displayRotation = Surface.ROTATION_0;

    public volatile int steadyShutterCount = 0;
    public volatile int steadyDelayedCount = 0;
    public volatile long totalSteadyWaitMs = 0L;
    public volatile float lastPeakDps = 0f;
    public volatile float lastReleaseDps = 0f;
    public volatile long lastWaitMs = 0L;

    private GyroStabilizerEngine() {}

    public static GyroStabilizerEngine get() {
        if (sInstance == null) {
            synchronized (GyroStabilizerEngine.class) {
                if (sInstance == null) {
                    sInstance = new GyroStabilizerEngine();
                }
            }
        }
        return sInstance;
    }

    public synchronized void acquire(Context ctx) {
        if (ctx == null) return;
        activeRefCount++;
        if (registered) return;
        try {
            if (sensorManager == null) {
                sensorManager = (SensorManager) ctx.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
            }
            if (sensorManager == null) return;
            if (gyroSensor == null) {
                gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            }
            if (gyroSensor == null) {
                Log.w(TAG, "No hardware gyroscope available");
                return;
            }
            if (sensorThread == null || !sensorThread.isAlive()) {
                sensorThread = new HandlerThread("MYUI-CamStab-Gyro", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY);
                sensorThread.start();
                sensorHandler = new Handler(sensorThread.getLooper());
            }
            resetIntegrators();
            registered = sensorManager.registerListener(this, gyroSensor, 5000, sensorHandler);
        } catch (Throwable t) {
            Log.w(TAG, "acquire gyro failed: " + t.getMessage());
        }
    }

    public synchronized void release() {
        if (activeRefCount > 0) activeRefCount--;
        if (activeRefCount > 0) return;
        forceStop();
    }

    public synchronized void forceStop() {
        activeRefCount = 0;
        if (registered && sensorManager != null) {
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {}
        }
        registered = false;
        resetIntegrators();
    }

    public void setCameraGeometry(boolean front, int rotation) {
        if (this.isFrontCamera != front || this.displayRotation != rotation) {
            this.isFrontCamera = front;
            this.displayRotation = rotation;
            resetIntegrators();
        }
    }

    public void resetIntegrators() {
        synchronized (stateLock) {
            lastEventNs = 0L;
            compAngleX = 0f;
            compAngleY = 0f;
            compAngleRoll = 0f;
            instOmegaRad = 0f;
            smoothOmegaRad = 0f;
            recentPeakRad = 0f;
        }
    }

    public boolean isRunning() {
        return registered;
    }

    public float getAngularSpeedDps() {
        return smoothOmegaRad * RAD_TO_DEG;
    }

    public float getInstantSpeedDps() {
        return instOmegaRad * RAD_TO_DEG;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null || event.sensor.getType() != Sensor.TYPE_GYROSCOPE) return;
        float wx = event.values[0];
        float wy = event.values[1];
        float wz = event.values[2];

        float mag = (float) Math.sqrt(wx * wx + wy * wy + wz * wz);
        long nowMs = SystemClock.uptimeMillis();

        synchronized (stateLock) {
            float dt = 0f;
            if (lastEventNs != 0L) {
                dt = (event.timestamp - lastEventNs) * 1e-9f;
            }
            lastEventNs = event.timestamp;
            if (dt <= 0f || dt > 0.1f) {
                dt = 0.005f;
            }

            instOmegaRad = mag;
            float alpha = mag > smoothOmegaRad ? 0.55f : 0.25f;
            smoothOmegaRad = smoothOmegaRad + alpha * (mag - smoothOmegaRad);

            if (mag >= recentPeakRad || (nowMs - recentPeakTimeMs) > 200L) {
                recentPeakRad = mag;
                recentPeakTimeMs = nowMs;
            }

            float gx;
            float gy;
            switch (displayRotation) {
                case Surface.ROTATION_90:
                    gx = -wy;
                    gy = wx;
                    break;
                case Surface.ROTATION_180:
                    gx = -wx;
                    gy = -wy;
                    break;
                case Surface.ROTATION_270:
                    gx = wy;
                    gy = -wx;
                    break;
                case Surface.ROTATION_0:
                default:
                    gx = wx;
                    gy = wy;
                    break;
            }

            float dxDelta = -gy * dt;
            float dyDelta = (isFrontCamera ? -gx : gx) * dt;
            float rollDelta = -wz * dt * ROLL_GAIN;

            float decayXY = (float) Math.exp(-dt / SPRING_TAU_SEC);
            float decayRoll = (float) Math.exp(-dt / ROLL_TAU_SEC);

            compAngleX = (compAngleX + dxDelta) * decayXY;
            compAngleY = (compAngleY + dyDelta) * decayXY;
            compAngleRoll = (compAngleRoll + rollDelta) * decayRoll;

            if (compAngleX > 0.18f) compAngleX = 0.18f;
            if (compAngleX < -0.18f) compAngleX = -0.18f;
            if (compAngleY > 0.18f) compAngleY = 0.18f;
            if (compAngleY < -0.18f) compAngleY = -0.18f;
            if (compAngleRoll > 0.08f) compAngleRoll = 0.08f;
            if (compAngleRoll < -0.08f) compAngleRoll = -0.08f;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    public void computePreviewCompensation(int viewW, int viewH, int strengthPct, int overscanPct, float[] out) {
        if (out == null || out.length < 3) return;
        if (!registered || viewW <= 0 || viewH <= 0 || strengthPct <= 0 || overscanPct <= 0) {
            out[0] = 0f;
            out[1] = 0f;
            out[2] = 0f;
            return;
        }
        float ax, ay, ar;
        synchronized (stateLock) {
            ax = compAngleX;
            ay = compAngleY;
            ar = compAngleRoll;
        }
        float gain = strengthPct / 100f;
        float focalPx = Math.min(viewW, viewH) * 0.96f;
        float rawTx = ax * focalPx * gain;
        float rawTy = ay * focalPx * gain;
        float rawRollDeg = ar * RAD_TO_DEG * gain;

        float maxTx = viewW * (overscanPct / 200f) * 0.88f;
        float maxTy = viewH * (overscanPct / 200f) * 0.88f;
        float maxRoll = Math.min(3.5f, overscanPct * 0.22f);

        out[0] = softClamp(rawTx, maxTx);
        out[1] = softClamp(rawTy, maxTy);
        out[2] = softClamp(rawRollDeg, maxRoll);
    }

    private static float softClamp(float v, float limit) {
        if (limit <= 0.001f) return 0f;
        return (float) (limit * Math.tanh(v / limit));
    }

    public long waitUntilSteadySync(float thresholdRad, int maxWaitMs) {
        steadyShutterCount++;
        if (!registered) {
            lastWaitMs = 0L;
            return 0L;
        }
        long start = SystemClock.uptimeMillis();
        float peak = Math.max(instOmegaRad, smoothOmegaRad);
        if (peak <= thresholdRad) {
            lastPeakDps = peak * RAD_TO_DEG;
            lastReleaseDps = instOmegaRad * RAD_TO_DEG;
            lastWaitMs = 0L;
            return 0L;
        }

        steadyDelayedCount++;
        long deadline = start + Math.max(40, maxWaitMs);
        int calmStreak = 0;

        while (SystemClock.uptimeMillis() < deadline) {
            float cur = Math.max(instOmegaRad, smoothOmegaRad * 0.85f);
            if (cur > peak) peak = cur;

            if (cur <= thresholdRad) {
                calmStreak++;
                if (calmStreak >= 2) break;
            } else {
                calmStreak = 0;
            }
            try {
                Thread.sleep(10L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        long waited = SystemClock.uptimeMillis() - start;
        totalSteadyWaitMs += waited;
        lastPeakDps = peak * RAD_TO_DEG;
        lastReleaseDps = instOmegaRad * RAD_TO_DEG;
        lastWaitMs = waited;
        return waited;
    }

    public void runWhenSteadyAsync(final Handler handler, final float thresholdRad, final int maxWaitMs, final Runnable action) {
        steadyShutterCount++;
        if (!registered || handler == null) {
            lastWaitMs = 0L;
            action.run();
            return;
        }
        final float initialPeak = Math.max(instOmegaRad, smoothOmegaRad);
        if (initialPeak <= thresholdRad) {
            lastPeakDps = initialPeak * RAD_TO_DEG;
            lastReleaseDps = instOmegaRad * RAD_TO_DEG;
            lastWaitMs = 0L;
            action.run();
            return;
        }

        steadyDelayedCount++;
        final long start = SystemClock.uptimeMillis();
        final long deadline = start + Math.max(40, maxWaitMs);
        final float[] peakBox = new float[] { initialPeak };
        final int[] calmStreak = new int[] { 0 };

        final Runnable poll = new Runnable() {
            @Override
            public void run() {
                float cur = Math.max(instOmegaRad, smoothOmegaRad * 0.85f);
                if (cur > peakBox[0]) peakBox[0] = cur;
                boolean calm = false;
                if (cur <= thresholdRad) {
                    calmStreak[0]++;
                    if (calmStreak[0] >= 2) calm = true;
                } else {
                    calmStreak[0] = 0;
                }
                long now = SystemClock.uptimeMillis();
                if (calm || now >= deadline || !registered) {
                    long waited = now - start;
                    totalSteadyWaitMs += waited;
                    lastPeakDps = peakBox[0] * RAD_TO_DEG;
                    lastReleaseDps = instOmegaRad * RAD_TO_DEG;
                    lastWaitMs = waited;
                    action.run();
                } else {
                    handler.postDelayed(this, 12L);
                }
            }
        };
        handler.postDelayed(poll, 12L);
    }
}
