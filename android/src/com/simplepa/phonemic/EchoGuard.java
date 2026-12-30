package com.simplepa.phonemic;

/**
 * Turns the mic down, gently, when it hears only something much quieter than recent speech:
 * the likely sign of the loudspeaker coming back. It never closes inside a word, and never
 * mutes completely, because cutting speech is worse than a faint echo. Works on 10 ms blocks.
 */
final class EchoGuard {
    private static final int WINDOW = 80;      // look back 800 ms
    private static final int HOLD = 18;        // stay open 180 ms, longer than gaps inside words
    private static final float CLOSE = 0.12f;  // fade down over roughly 100 ms

    private final float[] past = new float[WINDOW];
    private int pos;
    private int hold = HOLD;
    private float envelope;
    private float gain = 1;

    /** strength runs from 0 (off) to 1 (strongest). Returns the gain at the end of the block. */
    float process(short[] buf, int n, float strength) {
        if (n == 0) return gain;
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
        float level = (float) Math.sqrt(sum / n);
        envelope = Math.max(level, envelope * 0.85f);

        float recent = 0;
        for (float p : past) recent = Math.max(recent, p);
        if (envelope >= recent * strength * 0.35f) hold = HOLD;
        else if (hold > 0) hold--;

        float floor = 1 - 0.85f * strength;
        float next = hold > 0 ? 1 : gain + (floor - gain) * CLOSE;
        for (int i = 0; i < n; i++) {
            buf[i] = (short) (buf[i] * (gain + (next - gain) * (i + 1) / n));
        }
        gain = next;
        pos = (pos + 1) % WINDOW;
        past[pos] = level * gain;
        return gain;
    }
}
