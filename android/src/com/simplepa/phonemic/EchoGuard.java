package com.simplepa.phonemic;

/**
 * Mutes the mic when it hears only something quieter than what was sent in the last moments,
 * which is what a returning loudspeaker echo looks like. Works on 10 ms blocks.
 */
final class EchoGuard {
    private static final int WINDOW = 80; // look back 800 ms
    private static final int SKIP = 8;    // Bluetooth echo never returns within 80 ms
    private static final int HOLD = 5;    // stay open 50 ms between syllables

    private final float[] sent = new float[WINDOW];
    private int pos;
    private int hold;
    private float gate = 1;

    /** strength runs from 0 (off) to 1 (only the loudest speech passes). */
    void process(short[] buf, int n, float strength) {
        if (n == 0) return;
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
        float level = (float) Math.sqrt(sum / n);

        float recent = 0;
        for (int age = SKIP; age < WINDOW; age++) {
            recent = Math.max(recent, sent[(pos - age + WINDOW) % WINDOW]);
        }
        if (level >= recent * strength) hold = HOLD;
        else if (hold > 0) hold--;
        float target = hold > 0 ? 1 : 0;

        for (int i = 0; i < n; i++) {
            buf[i] = (short) (buf[i] * (gate + (target - gate) * (i + 1) / n));
        }
        gate = target;
        pos = (pos + 1) % WINDOW;
        sent[pos] = level * target;
    }
}
