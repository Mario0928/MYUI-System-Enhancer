package com.mario.myuienhance.callrec;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.os.Binder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dual-stream system-level VoIP call recording engine running inside system_server (UID 1000).
 */
public final class CallAudioEngine {

    private static final String TAG = CallRecConfig.TAG;

    public static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_SAMPLES = 320; // 20 ms at 16 kHz
    private static final int RING_CAPACITY = SAMPLE_RATE * 2;

    private static final int MIX_ROLE_PLAYERS = 0;
    private static final int RULE_MATCH_ATTRIBUTE_USAGE = 1;
    private static final int RULE_MATCH_UID = 4;
    private static final int ROUTE_FLAG_LOOP_BACK_RENDER = 3;

    public static final class SessionStats {
        public long startWallMs;
        public long durationMs;
        public String actualFormat = CallRecConfig.FMT_M4A;
        public String channelMode = CallRecConfig.CH_MONO;
        public int policyRegStatus = -999;
        public boolean rxActive;
        public boolean txActive;
        public boolean txSilenced;
        public int txSourceUsed = -1;
        public long rxSamples;
        public long txSamples;
        public long rxNonZeroSamples;
        public long txNonZeroSamples;
        public float rxPeakDb = -96.0f;
        public float txPeakDb = -96.0f;
        public float rxRmsDb = -96.0f;
        public float txRmsDb = -96.0f;
        public String rxStatus = "idle";
        public String txStatus = "idle";
        public String encoderStatus = "idle";
    }

    private final Context systemContext;
    private final Looper policyLooper;
    private final CallRecConfig cfg;
    private final int targetUid;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final PcmRingBuffer rxRing = new PcmRingBuffer(RING_CAPACITY);
    private final PcmRingBuffer txRing = new PcmRingBuffer(RING_CAPACITY);
    private final SessionStats stats = new SessionStats();

    private File outputFile;
    private Object audioPolicyObj;
    private AudioRecord rxRecord;
    private volatile AudioRecord txRecord;

    private Thread rxThread;
    private Thread txThread;
    private Thread mixerThread;

    public CallAudioEngine(Context systemContext, Looper policyLooper, CallRecConfig cfg, int targetUid) {
        this.systemContext = systemContext;
        this.policyLooper = policyLooper;
        this.cfg = cfg;
        this.targetUid = targetUid;
        this.stats.actualFormat = cfg.format;
        this.stats.channelMode = cfg.channelMode;
    }

    public boolean start(File outFile) {
        if (outFile == null) {
            stats.encoderStatus = "null output file";
            return false;
        }
        if (!running.compareAndSet(false, true)) return false;
        this.outputFile = outFile;
        this.stats.startWallMs = System.currentTimeMillis();

        long ident = Binder.clearCallingIdentity();
        try {
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();

            setupRxLoopback();

            int initialTxSource = (cfg.txSourceMode == CallRecConfig.TX_SRC_AUTO)
                    ? MediaRecorder.AudioSource.VOICE_RECOGNITION
                    : cfg.txSourceMode;
            setupTxMic(initialTxSource);

            if (rxRecord == null && txRecord == null) {
                Log.e(TAG, "Both RX and TX failed to initialize");
                running.set(false);
                cleanupAudioLocked();
                return false;
            }

            if (rxRecord != null) {
                rxThread = new Thread(new Runnable() {
                    @Override public void run() { rxReadLoop(); }
                }, "MYUI-CallRec-RX");
                rxThread.setPriority(Thread.NORM_PRIORITY + 1);
                rxThread.start();
            }

            if (txRecord != null) {
                txThread = new Thread(new Runnable() {
                    @Override public void run() { txReadLoop(); }
                }, "MYUI-CallRec-TX");
                txThread.setPriority(Thread.NORM_PRIORITY + 1);
                txThread.start();
            }

            mixerThread = new Thread(new Runnable() {
                @Override public void run() { mixerWriteLoop(); }
            }, "MYUI-CallRec-Mix");
            mixerThread.setPriority(Thread.NORM_PRIORITY + 1);
            mixerThread.start();

            Log.i(TAG, "Engine started: uid=" + targetUid + " rx=" + stats.rxStatus
                    + " tx=" + stats.txStatus + " fmt=" + cfg.format + " ch=" + cfg.channelMode);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Engine start threw", t);
            stats.encoderStatus = "start err: " + t.getMessage();
            running.set(false);
            cleanupAudioLocked();
            return false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    public SessionStats stop() {
        long elapsed = stats.startWallMs > 0 ? (System.currentTimeMillis() - stats.startWallMs) : 0;
        running.set(false);

        long ident = Binder.clearCallingIdentity();
        try {
            try {
                if (rxRecord != null && rxRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    rxRecord.stop();
                }
            } catch (Throwable ignored) {}
            try {
                AudioRecord tx = txRecord;
                if (tx != null && tx.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    tx.stop();
                }
            } catch (Throwable ignored) {}

            joinQuietly(rxThread, 1000);
            joinQuietly(txThread, 1000);
            joinQuietly(mixerThread, 2500);
            cleanupAudioLocked();
        } finally {
            Binder.restoreCallingIdentity(ident);
        }

        stats.durationMs = elapsed;
        stats.rxSamples = rxRing.getTotalWritten();
        stats.txSamples = txRing.getTotalWritten();
        stats.rxNonZeroSamples = rxRing.getTotalNonZeroSamples();
        stats.txNonZeroSamples = txRing.getTotalNonZeroSamples();
        stats.rxPeakDb = rxRing.getPeakDb();
        stats.txPeakDb = txRing.getPeakDb();
        stats.rxRmsDb = rxRing.getRmsDb();
        stats.txRmsDb = txRing.getRmsDb();
        return stats;
    }

    public SessionStats snapshotStats() {
        SessionStats s = new SessionStats();
        s.startWallMs = stats.startWallMs;
        s.durationMs = stats.startWallMs > 0 ? (System.currentTimeMillis() - stats.startWallMs) : 0;
        s.actualFormat = stats.actualFormat;
        s.channelMode = stats.channelMode;
        s.policyRegStatus = stats.policyRegStatus;
        s.rxActive = stats.rxActive;
        s.txActive = stats.txActive;
        s.txSilenced = stats.txSilenced;
        s.txSourceUsed = stats.txSourceUsed;
        s.rxSamples = rxRing.getTotalWritten();
        s.txSamples = txRing.getTotalWritten();
        s.rxNonZeroSamples = rxRing.getTotalNonZeroSamples();
        s.txNonZeroSamples = txRing.getTotalNonZeroSamples();
        s.rxPeakDb = rxRing.getPeakDb();
        s.txPeakDb = txRing.getPeakDb();
        s.rxRmsDb = rxRing.getRmsDb();
        s.txRmsDb = txRing.getRmsDb();
        s.rxStatus = stats.rxStatus;
        s.txStatus = stats.txStatus;
        s.encoderStatus = stats.encoderStatus;
        return s;
    }

    private void setupRxLoopback() {
        if (targetUid > 0 && tryRegisterRxMix(targetUid)) return;
        tryRegisterRxMix(-1);
    }

    private boolean tryRegisterRxMix(int uidFilter) {
        Object policy = null;
        try {
            Class<?> ruleBuilderCls = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
            Object ruleBuilder = ruleBuilderCls.getConstructor().newInstance();

            ruleBuilderCls.getMethod("setTargetMixRole", int.class).invoke(ruleBuilder, MIX_ROLE_PLAYERS);

            Method addRule = ruleBuilderCls.getMethod("addRule", AudioAttributes.class, int.class);
            addRule.invoke(ruleBuilder,
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build(),
                    RULE_MATCH_ATTRIBUTE_USAGE);
            addRule.invoke(ruleBuilder,
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING).build(),
                    RULE_MATCH_ATTRIBUTE_USAGE);

            if (uidFilter > 0) {
                ruleBuilderCls.getMethod("addMixRule", int.class, Object.class)
                        .invoke(ruleBuilder, RULE_MATCH_UID, Integer.valueOf(uidFilter));
            }
            try {
                ruleBuilderCls.getMethod("allowPrivilegedPlaybackCapture", boolean.class).invoke(ruleBuilder, Boolean.TRUE);
            } catch (Throwable ignored) {}
            try {
                ruleBuilderCls.getMethod("voiceCommunicationCaptureAllowed", boolean.class).invoke(ruleBuilder, Boolean.TRUE);
            } catch (Throwable ignored) {}

            Object rule = ruleBuilderCls.getMethod("build").invoke(ruleBuilder);

            AudioFormat mixFormat = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();

            Class<?> ruleCls = Class.forName("android.media.audiopolicy.AudioMixingRule");
            Class<?> mixBuilderCls = Class.forName("android.media.audiopolicy.AudioMix$Builder");
            Constructor<?> mixBuilderCtor = mixBuilderCls.getConstructor(ruleCls);
            Object mixBuilder = mixBuilderCtor.newInstance(rule);
            mixBuilderCls.getMethod("setFormat", AudioFormat.class).invoke(mixBuilder, mixFormat);
            mixBuilderCls.getMethod("setRouteFlags", int.class).invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK_RENDER);
            Object audioMix = mixBuilderCls.getMethod("build").invoke(mixBuilder);

            Class<?> mixCls = Class.forName("android.media.audiopolicy.AudioMix");
            Class<?> policyBuilderCls = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
            Object policyBuilder = policyBuilderCls.getConstructor(Context.class).newInstance(systemContext);
            if (policyLooper != null) {
                policyBuilderCls.getMethod("setLooper", Looper.class).invoke(policyBuilder, policyLooper);
            }
            policyBuilderCls.getMethod("addMix", mixCls).invoke(policyBuilder, audioMix);
            policy = policyBuilderCls.getMethod("build").invoke(policyBuilder);

            Class<?> policyCls = Class.forName("android.media.audiopolicy.AudioPolicy");
            int regStatus = (Integer) AudioManager.class.getMethod("registerAudioPolicyStatic", policyCls).invoke(null, policy);
            stats.policyRegStatus = regStatus;
            if (regStatus != 0) {
                stats.rxStatus = "registerAudioPolicy failed(" + regStatus + ")";
                return false;
            }

            AudioRecord sink = (AudioRecord) policyCls.getMethod("createAudioRecordSink", mixCls).invoke(policy, audioMix);
            if (sink == null || sink.getState() != AudioRecord.STATE_INITIALIZED) {
                stats.rxStatus = "sink uninitialized";
                unregisterPolicyQuietly(policy);
                return false;
            }

            sink.startRecording();
            if (sink.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                stats.rxStatus = "RX startRecording failed";
                try { sink.release(); } catch (Throwable ignored) {}
                unregisterPolicyQuietly(policy);
                return false;
            }

            this.audioPolicyObj = policy;
            this.rxRecord = sink;
            this.stats.rxActive = true;
            this.stats.rxStatus = uidFilter > 0 ? ("ok(uid=" + uidFilter + ")") : "ok(global-voip)";
            return true;
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            stats.rxStatus = "err(" + cause.getClass().getSimpleName() + ": " + cause.getMessage() + ")";
            if (policy != null) unregisterPolicyQuietly(policy);
            return false;
        }
    }

    private boolean setupTxMic(int audioSource) {
        AudioRecord rec = null;
        try {
            int minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(minBuf * 4, SAMPLE_RATE * 2 / 4);

            AudioAttributes.Builder attrBuilder = new AudioAttributes.Builder();
            try {
                AudioAttributes.Builder.class.getMethod("setCapturePreset", int.class).invoke(attrBuilder, audioSource);
            } catch (Throwable ignored) {
                AudioAttributes.Builder.class.getMethod("setInternalCapturePreset", int.class).invoke(attrBuilder, audioSource);
            }
            try {
                AudioAttributes.Builder.class.getMethod("setPrivacySensitive", boolean.class).invoke(attrBuilder, Boolean.FALSE);
            } catch (Throwable ignored) {}

            AudioAttributes attrs = attrBuilder.build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build();

            AudioRecord.Builder rb = new AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufBytes);
            try {
                AudioRecord.Builder.class.getMethod("setContext", Context.class).invoke(rb, systemContext);
            } catch (Throwable ignored) {}
            try {
                AudioRecord.Builder.class.getMethod("setAudioAttributes", AudioAttributes.class).invoke(rb, attrs);
            } catch (Throwable t) {
                rb.setAudioSource(audioSource);
            }
            try {
                AudioRecord.Builder.class.getMethod("setPrivacySensitive", boolean.class).invoke(rb, Boolean.FALSE);
            } catch (Throwable ignored) {}

            rec = rb.build();
            if (rec == null || rec.getState() != AudioRecord.STATE_INITIALIZED) {
                stats.txStatus = "uninitialized(src=" + audioSource + ")";
                if (rec != null) try { rec.release(); } catch (Throwable ignored) {}
                return false;
            }

            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                stats.txStatus = "startRecording failed";
                try { rec.release(); } catch (Throwable ignored) {}
                return false;
            }

            this.txRecord = rec;
            this.stats.txActive = true;
            this.stats.txSourceUsed = audioSource;
            this.stats.txStatus = "ok(src=" + sourceName(audioSource) + ")";
            return true;
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            stats.txStatus = "err(" + cause.getClass().getSimpleName() + ": " + cause.getMessage() + ")";
            if (rec != null) try { rec.release(); } catch (Throwable ignored) {}
            return false;
        }
    }

    private void rxReadLoop() {
        short[] chunk = new short[CHUNK_SAMPLES];
        while (running.get()) {
            AudioRecord rec = rxRecord;
            if (rec == null) break;
            int n = rec.read(chunk, 0, chunk.length, AudioRecord.READ_NON_BLOCKING);
            if (n > 0) rxRing.write(chunk, 0, n);
            else if (n == 0) SystemClock.sleep(5);
            else SystemClock.sleep(20);
        }
    }

    private void txReadLoop() {
        short[] chunk = new short[CHUNK_SAMPLES];
        long silencedSinceMs = 0;
        int fallbackStage = 0;
        long lastCheckMs = SystemClock.elapsedRealtime();

        while (running.get()) {
            AudioRecord rec = txRecord;
            if (rec == null) break;
            int n = rec.read(chunk, 0, chunk.length, AudioRecord.READ_NON_BLOCKING);
            if (n > 0) txRing.write(chunk, 0, n);
            else if (n == 0) SystemClock.sleep(5);
            else SystemClock.sleep(20);

            long now = SystemClock.elapsedRealtime();
            if (now - lastCheckMs >= 400) {
                lastCheckMs = now;
                boolean silenced = false;
                try {
                    AudioRecordingConfiguration arc = rec.getActiveRecordingConfiguration();
                    if (arc != null) silenced = arc.isClientSilenced();
                } catch (Throwable ignored) {}
                stats.txSilenced = silenced;

                if (silenced) {
                    if (silencedSinceMs == 0) {
                        silencedSinceMs = now;
                    } else if (cfg.txSourceMode == CallRecConfig.TX_SRC_AUTO
                            && now - silencedSinceMs > 800 && fallbackStage < 2) {
                        int nextSource = (fallbackStage == 0)
                                ? MediaRecorder.AudioSource.MIC
                                : MediaRecorder.AudioSource.UNPROCESSED;
                        fallbackStage++;
                        silencedSinceMs = 0;
                        long ident = Binder.clearCallingIdentity();
                        try {
                            try { rec.stop(); } catch (Throwable ignored) {}
                            try { rec.release(); } catch (Throwable ignored) {}
                            txRecord = null;
                            if (!setupTxMic(nextSource)) break;
                        } finally {
                            Binder.restoreCallingIdentity(ident);
                        }
                    }
                } else {
                    silencedSinceMs = 0;
                }
            }
        }
    }

    private void mixerWriteLoop() {
        boolean stereo = CallRecConfig.CH_STEREO.equals(cfg.channelMode);
        int channels = stereo ? 2 : 1;
        boolean useWav = CallRecConfig.FMT_WAV.equals(cfg.format);

        if (!useWav) {
            if (encodeM4aLoop(channels, stereo)) return;
        }
        encodeWavLoop(channels, stereo);
    }

    private boolean encodeM4aLoop(int channels, boolean stereo) {
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        boolean muxerStarted = false;
        int trackIndex = -1;

        try {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, channels);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, channels == 2 ? 96000 : 64000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            stats.actualFormat = CallRecConfig.FMT_M4A;
            stats.encoderStatus = "encoding-m4a";

            short[] rxBuf = new short[CHUNK_SAMPLES];
            short[] txBuf = new short[CHUNK_SAMPLES];
            byte[] pcmBytes = new byte[CHUNK_SAMPLES * channels * 2];
            MediaCodec.BufferInfo bufInfo = new MediaCodec.BufferInfo();

            long totalFrames = 0;
            long nextTickMs = SystemClock.elapsedRealtime() + 20;

            while (running.get()) {
                long now = SystemClock.elapsedRealtime();
                long wait = nextTickMs - now;
                if (wait > 0) SystemClock.sleep(wait);
                nextTickMs += 20;
                if (now - nextTickMs > 200) nextTickMs = now + 20;

                mixChunkToBytes(rxBuf, txBuf, pcmBytes, stereo);

                int inIdx = codec.dequeueInputBuffer(20000);
                if (inIdx >= 0) {
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    if (inBuf != null) {
                        inBuf.clear();
                        int toCopy = Math.min(inBuf.capacity(), pcmBytes.length);
                        inBuf.put(pcmBytes, 0, toCopy);
                        long ptsUs = (totalFrames * 1_000_000L) / SAMPLE_RATE;
                        codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0);
                        totalFrames += CHUNK_SAMPLES;
                    }
                }

                int[] trackHolder = new int[]{trackIndex};
                boolean[] startedHolder = new boolean[]{muxerStarted};
                drainEncoder(codec, muxer, bufInfo, trackHolder, startedHolder, false);
                trackIndex = trackHolder[0];
                muxerStarted = startedHolder[0];
            }

            int eosIdx = codec.dequeueInputBuffer(50000);
            if (eosIdx >= 0) {
                long ptsUs = (totalFrames * 1_000_000L) / SAMPLE_RATE;
                codec.queueInputBuffer(eosIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            int[] trackHolder = new int[]{trackIndex};
            boolean[] startedHolder = new boolean[]{muxerStarted};
            drainEncoder(codec, muxer, bufInfo, trackHolder, startedHolder, true);
            trackIndex = trackHolder[0];
            muxerStarted = startedHolder[0];

            stats.encoderStatus = muxerStarted ? "ok-m4a" : "empty-m4a";
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "M4A encode failed", t);
            stats.encoderStatus = "m4a-err: " + t.getMessage();
            return false;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) {}
            try { if (muxer != null) { if (muxerStarted) muxer.stop(); muxer.release(); } } catch (Throwable ignored) {}
        }
    }

    private void drainEncoder(MediaCodec codec, MediaMuxer muxer, MediaCodec.BufferInfo info,
                              int[] trackIndexHolder, boolean[] muxerStartedHolder, boolean endOfStream) {
        long deadline = SystemClock.elapsedRealtime() + (endOfStream ? 1500 : 15);
        while (true) {
            int outIdx = codec.dequeueOutputBuffer(info, endOfStream ? 10000 : 0);
            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream || SystemClock.elapsedRealtime() >= deadline) break;
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStartedHolder[0]) {
                    trackIndexHolder[0] = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStartedHolder[0] = true;
                }
            } else if (outIdx >= 0) {
                ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                if (outBuf != null && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        && info.size > 0 && muxerStartedHolder[0]) {
                    outBuf.position(info.offset);
                    outBuf.limit(info.offset + info.size);
                    muxer.writeSampleData(trackIndexHolder[0], outBuf, info);
                }
                codec.releaseOutputBuffer(outIdx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            } else {
                break;
            }
        }
    }

    private void encodeWavLoop(int channels, boolean stereo) {
        FileOutputStream fos = null;
        long totalDataBytes = 0;
        try {
            fos = new FileOutputStream(outputFile);
            FileChannel fc = fos.getChannel();
            fc.position(0);
            fos.write(buildWavHeader(0, SAMPLE_RATE, channels, 16));

            stats.actualFormat = CallRecConfig.FMT_WAV;
            stats.encoderStatus = "encoding-wav";

            short[] rxBuf = new short[CHUNK_SAMPLES];
            short[] txBuf = new short[CHUNK_SAMPLES];
            byte[] pcmBytes = new byte[CHUNK_SAMPLES * channels * 2];

            long nextTickMs = SystemClock.elapsedRealtime() + 20;
            while (running.get()) {
                long now = SystemClock.elapsedRealtime();
                long wait = nextTickMs - now;
                if (wait > 0) SystemClock.sleep(wait);
                nextTickMs += 20;
                if (now - nextTickMs > 200) nextTickMs = now + 20;

                mixChunkToBytes(rxBuf, txBuf, pcmBytes, stereo);
                fos.write(pcmBytes);
                totalDataBytes += pcmBytes.length;
            }

            fos.flush();
            fc.write(ByteBuffer.wrap(buildWavHeader(totalDataBytes, SAMPLE_RATE, channels, 16)), 0L);
            fos.flush();
            stats.encoderStatus = "ok-wav";
        } catch (Throwable t) {
            Log.e(TAG, "WAV encode failed", t);
            stats.encoderStatus = "wav-err: " + t.getMessage();
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
        }
    }

    private void mixChunkToBytes(short[] rxBuf, short[] txBuf, byte[] outBytes, boolean stereo) {
        rxRing.readOrZero(rxBuf, CHUNK_SAMPLES);
        txRing.readOrZero(txBuf, CHUNK_SAMPLES);
        float rxG = cfg.rxGain;
        float txG = cfg.txGain;

        if (stereo) {
            int bi = 0;
            for (int i = 0; i < CHUNK_SAMPLES; i++) {
                short l = softClip((txBuf[i] * txG) / 32768.0f);
                short r = softClip((rxBuf[i] * rxG) / 32768.0f);
                outBytes[bi++] = (byte) (l & 0xff);
                outBytes[bi++] = (byte) ((l >> 8) & 0xff);
                outBytes[bi++] = (byte) (r & 0xff);
                outBytes[bi++] = (byte) ((r >> 8) & 0xff);
            }
        } else {
            int bi = 0;
            for (int i = 0; i < CHUNK_SAMPLES; i++) {
                float mixed = (txBuf[i] * txG + rxBuf[i] * rxG) / 32768.0f;
                short s = softClip(mixed);
                outBytes[bi++] = (byte) (s & 0xff);
                outBytes[bi++] = (byte) ((s >> 8) & 0xff);
            }
        }
    }

    private static short softClip(float x) {
        float abs = Math.abs(x);
        if (abs > 0.85f) {
            float excess = abs - 0.85f;
            float compressed = 0.85f + 0.15f * (float) Math.tanh(excess / 0.15f);
            x = x < 0 ? -compressed : compressed;
        }
        int val = Math.round(x * 32767.0f);
        if (val > 32767) val = 32767;
        if (val < -32768) val = -32768;
        return (short) val;
    }

    private static byte[] buildWavHeader(long dataBytes, int sampleRate, int channels, int bitsPerSample) {
        long byteRate = (long) sampleRate * channels * bitsPerSample / 8;
        int blockAlign = channels * bitsPerSample / 8;
        long chunkSize = 36 + dataBytes;
        ByteBuffer bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        bb.put(new byte[]{'R', 'I', 'F', 'F'});
        bb.putInt((int) Math.min(chunkSize, 0x7fffffffL));
        bb.put(new byte[]{'W', 'A', 'V', 'E'});
        bb.put(new byte[]{'f', 'm', 't', ' '});
        bb.putInt(16);
        bb.putShort((short) 1);
        bb.putShort((short) channels);
        bb.putInt(sampleRate);
        bb.putInt((int) byteRate);
        bb.putShort((short) blockAlign);
        bb.putShort((short) bitsPerSample);
        bb.put(new byte[]{'d', 'a', 't', 'a'});
        bb.putInt((int) Math.min(dataBytes, 0x7fffffffL));
        return bb.array();
    }

    private void cleanupAudioLocked() {
        try { if (rxRecord != null) { rxRecord.release(); rxRecord = null; } } catch (Throwable ignored) {}
        try { AudioRecord tx = txRecord; if (tx != null) { tx.release(); txRecord = null; } } catch (Throwable ignored) {}
        if (audioPolicyObj != null) {
            unregisterPolicyQuietly(audioPolicyObj);
            audioPolicyObj = null;
        }
    }

    private void unregisterPolicyQuietly(Object policy) {
        try {
            Class<?> policyCls = Class.forName("android.media.audiopolicy.AudioPolicy");
            AudioManager.class.getMethod("unregisterAudioPolicyAsyncStatic", policyCls).invoke(null, policy);
        } catch (Throwable t) {
            try {
                AudioManager am = (AudioManager) systemContext.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    Class<?> policyCls = Class.forName("android.media.audiopolicy.AudioPolicy");
                    AudioManager.class.getMethod("unregisterAudioPolicyAsync", policyCls).invoke(am, policy);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void joinQuietly(Thread t, long timeoutMs) {
        if (t == null) return;
        try { t.join(timeoutMs); } catch (InterruptedException ignored) {}
    }

    public static String sourceName(int src) {
        switch (src) {
            case MediaRecorder.AudioSource.VOICE_RECOGNITION: return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.MIC: return "MIC";
            case MediaRecorder.AudioSource.UNPROCESSED: return "UNPROCESSED";
            case MediaRecorder.AudioSource.DEFAULT: return "DEFAULT";
            default: return "SRC_" + src;
        }
    }
}
