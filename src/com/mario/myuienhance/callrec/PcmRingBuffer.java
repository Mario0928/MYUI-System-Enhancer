package com.mario.myuienhance.callrec;

public final class PcmRingBuffer {

    private final short[] buf;
    private final int cap;
    private int readPos;
    private int writePos;
    private int count;

    private long totalWritten;
    private long totalNonZeroSamples;
    private int maxAbsSample;
    private double sumSquares;
    private long rmsSampleCount;

    public PcmRingBuffer(int capacitySamples) {
        this.cap = capacitySamples;
        this.buf = new short[capacitySamples];
    }

    public synchronized void write(short[] src, int offset, int len) {
        if (len <= 0) return;
        int localPeak = 0;
        long localNonZero = 0;
        double localSq = 0;

        for (int i = 0; i < len; i++) {
            short s = src[offset + i];
            int a = s < 0 ? -s : s;
            if (a > localPeak) localPeak = a;
            if (a > 8) localNonZero++;
            localSq += (double) s * (double) s;

            buf[writePos] = s;
            writePos = (writePos + 1) % cap;
            if (count == cap) {
                readPos = (readPos + 1) % cap;
            } else {
                count++;
            }
        }

        totalWritten += len;
        totalNonZeroSamples += localNonZero;
        if (localPeak > maxAbsSample) maxAbsSample = localPeak;
        sumSquares += localSq;
        rmsSampleCount += len;
    }

    public synchronized int readOrZero(short[] dst, int len) {
        int avail = Math.min(len, count);
        for (int i = 0; i < avail; i++) {
            dst[i] = buf[readPos];
            readPos = (readPos + 1) % cap;
        }
        count -= avail;
        for (int i = avail; i < len; i++) {
            dst[i] = 0;
        }
        return avail;
    }

    public synchronized long getTotalWritten() { return totalWritten; }
    public synchronized long getTotalNonZeroSamples() { return totalNonZeroSamples; }

    public synchronized float getRmsDb() {
        if (rmsSampleCount == 0) return -96.0f;
        double rms = Math.sqrt(sumSquares / rmsSampleCount) / 32768.0;
        if (rms < 1e-5) return -96.0f;
        return (float) (20.0 * Math.log10(rms));
    }

    public synchronized float getPeakDb() {
        if (maxAbsSample <= 0) return -96.0f;
        return (float) (20.0 * Math.log10(maxAbsSample / 32768.0));
    }
}
