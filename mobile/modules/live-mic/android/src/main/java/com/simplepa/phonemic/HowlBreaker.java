package com.simplepa.phonemic;

/**
 * Speech keeps dipping between syllables and words; a howl fills those dips. When loud sound has
 * almost no dips, this silences the loop briefly so it dies, then returns a little quieter.
 */
final class HowlBreaker {
    private static final int LOOK = 150;       // 1.5 seconds of blocks
    private static final int REST = 90;        // silence that outlasts the Bluetooth delay
    private static final float LOUD = 0.12f;

    private final float[] levels = new float[LOOK];
    private int pos, seen, rest;
    private float most = 1;                    // loudest gain allowed, lowered by each howl
    private float gain = 1;

    void process(short[] b) {
        double sum = 0;
        for (short s : b) sum += (double) s * s;
        levels[pos] = (float) (Math.sqrt(sum / b.length) / 32768);
        pos = (pos + 1) % LOOK;
        seen++;
        if (rest > 0) {
            rest--;
            seen = 0;
        } else if (seen >= LOOK) {
            float high = 0;
            int dips = 0;
            for (float v : levels) high = Math.max(high, v);
            for (float v : levels) if (v < high * 0.22f) dips++;
            if (high > LOUD * most && dips < LOOK / 20) {
                rest = REST;
                most = Math.max(0.2f, most * 0.7f);
            }
        }
        float target = rest > 0 ? 0 : most;
        for (int i = 0; i < b.length; i++) {
            gain += (target - gain) * 0.004f;
            b[i] = (short) (b[i] * gain);
        }
    }

    /** 100 until a howl has been stopped. */
    int percent() {
        return Math.round(most * 100);
    }
}
