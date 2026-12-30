package com.simplepa.phonemic;

import java.util.Arrays;

/**
 * Removes the loudspeaker's sound from the mic. It remembers what was sent, learns how late and
 * how loud that comes back at each pitch, and turns down only the pitches where echo is expected.
 * Voice and echo rarely share the same pitches at the same moment, so words stay whole.
 * Adds one block (10 ms) of delay.
 */
final class EchoRemover {
    private static final int BANDS = 24;
    private static final int PAST = 100;            // remembers 1 second
    private static final int MIN_LAG = 4, MAX_LAG = 90;
    private static final float TAIL = 0.80f;        // how slowly the room fades, per block
    private static final float QUIET = 1e-9f;

    private final int block, size, bins;
    private final float[] window, cos, sin;
    private final float[] micPrev, sentPrev, overlap, re, im;
    private final int[] edge = new int[BANDS + 1];
    private final int[] bandOf;

    private final float[][] sentPower = new float[PAST][];
    private final float[][] sentShape = new float[PAST][BANDS];
    private final float[] sentMean = new float[BANDS], micMean = new float[BANDS];
    private final float[] match = new float[PAST];
    private int now;                                // newest slot in the history
    private long frames;

    private int lag = -1;
    private float trust;
    private final float[] back = new float[BANDS];  // echo strength per band, natural log of power
    private final float[] smear, power, gain;

    EchoRemover(int rate) {
        block = rate / 100;
        int n = 1;
        while (n < 2 * block) n <<= 1;
        size = n;
        bins = n / 2 + 1;
        window = new float[2 * block];
        for (int i = 0; i < window.length; i++) {
            window[i] = (float) Math.sin(Math.PI * (i + 0.5) / window.length);
        }
        cos = new float[n / 2];
        sin = new float[n / 2];
        for (int i = 0; i < n / 2; i++) {
            cos[i] = (float) Math.cos(2 * Math.PI * i / n);
            sin[i] = (float) Math.sin(2 * Math.PI * i / n);
        }
        micPrev = new float[block];
        sentPrev = new float[block];
        overlap = new float[block];
        re = new float[n];
        im = new float[n];
        for (int i = 0; i < PAST; i++) sentPower[i] = new float[bins];
        smear = new float[bins];
        power = new float[bins];
        gain = new float[bins];
        Arrays.fill(gain, 1);
        Arrays.fill(back, (float) Math.log(0.05));

        // Bands from 100 Hz to 8 kHz, evenly spaced to the ear
        double lo = 100, hi = Math.min(8000, rate * 0.45);
        for (int b = 0; b <= BANDS; b++) {
            int at = (int) Math.round(lo * Math.pow(hi / lo, b / (double) BANDS) * n / rate);
            edge[b] = b == 0 ? Math.max(1, at) : Math.max(edge[b - 1] + 1, at);
        }
        bandOf = new int[bins];
        for (int k = 0, b = 0; k < bins; k++) {
            while (b < BANDS - 1 && k >= edge[b + 1]) b++;
            bandOf[k] = b;
        }
    }

    /** Cleans one block of mic sound in place. strength runs from 0 (off) to 1. */
    void clean(short[] mic, float strength) {
        load(mic, micPrev);
        fft(false);
        for (int k = 0; k < bins; k++) power[k] = re[k] * re[k] + im[k] * im[k] + QUIET;

        track();
        predict();
        shape(strength);

        for (int k = 0; k < bins; k++) {
            re[k] *= gain[k];
            im[k] *= gain[k];
            if (k > 0 && k < size / 2) {
                re[size - k] = re[k];
                im[size - k] = -im[k];
            }
        }
        fft(true);
        for (int i = 0; i < block; i++) {
            float v = overlap[i] + re[i] * window[i];
            overlap[i] = re[block + i] * window[block + i];
            mic[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v * 32768)));
        }
    }

    /** Call with each block exactly as it goes to the speaker. */
    void sent(short[] out) {
        load(out, sentPrev);
        fft(false);
        now = (now + 1) % PAST;
        frames++;
        float[] p = sentPower[now];
        for (int k = 0; k < bins; k++) p[k] = re[k] * re[k] + im[k] * im[k];
        outline(p, sentMean, sentShape[now]);
    }

    /** Learned delay in milliseconds, or -1 while unknown. */
    int delayMs() {
        return lag < 0 ? -1 : lag * 10;
    }

    /** How strongly the speaker returns to the mic, averaged over pitch, as a level ratio. */
    float returning() {
        if (lag < 0) return 0;
        float sum = 0;
        for (float b : back) sum += Math.exp(b);
        return (float) Math.sqrt(sum / BANDS);
    }

    private float cap = 16;

    /** Holds the mic gain below the point where the room would start to howl. Call once per block. */
    float safeGain(float wanted, float strength) {
        float back = returning();
        float limit = back > 0 ? Math.max(0.4f, Math.min(16, (0.26f + 0.05f * strength) / back)) : 16;
        cap += (limit - cap) * (limit < cap ? 0.05f : 0.004f);
        return Math.min(wanted, cap);
    }

    private void load(short[] in, float[] prev) {
        Arrays.fill(re, 0);
        Arrays.fill(im, 0);
        for (int i = 0; i < block; i++) {
            float v = in[i] / 32768f;
            re[i] = prev[i] * window[i];
            re[block + i] = v * window[block + i];
            prev[i] = v;
        }
    }

    /** Loudness per band compared with its own recent average, which reveals rhythm. */
    private void outline(float[] p, float[] mean, float[] out) {
        for (int b = 0; b < BANDS; b++) {
            float sum = 1e-6f;
            for (int k = edge[b]; k < edge[b + 1]; k++) sum += p[k];
            float v = (float) Math.log(sum);
            mean[b] += (v - mean[b]) * 0.02f;
            out[b] = Math.max(-3, Math.min(3, v - mean[b]));
        }
    }

    private final float[] micShape = new float[BANDS];

    /** Finds the delay at which the mic best repeats the rhythm of what was sent. */
    private void track() {
        outline(power, micMean, micShape);
        if (frames < PAST) return;
        float best = 0, sum = 0, sq = 0;
        int at = -1;
        for (int l = MIN_LAG; l <= MAX_LAG; l++) {
            float[] s = sentShape[(now - l + 1 + PAST) % PAST];
            float dot = 0;
            for (int b = 0; b < BANDS; b++) dot += s[b] * micShape[b];
            match[l] += (dot / BANDS - match[l]) * 0.004f;
        }
        // Speech has a slow rhythm of its own, so look for a peak that stands above its surroundings
        for (int l = MIN_LAG + 4; l <= MAX_LAG - 4; l++) {
            float v = match[l] - 0.5f * (match[l - 4] + match[l + 4]);
            sum += v;
            sq += v * v;
            if (v > best) {
                best = v;
                at = l;
            }
        }
        int n = MAX_LAG - MIN_LAG - 7;
        float mean = sum / n;
        float spread = (float) Math.sqrt(Math.max(1e-9f, sq / n - mean * mean));
        boolean clear = best > mean + 3 * spread;
        if (clear && lag >= 0 && Math.abs(at - lag) <= 1) {
            trust = Math.min(1, trust + 0.02f);
        } else if (clear) {
            trust -= 0.02f;
            if (trust <= 0) {
                lag = at;
                trust = 0.2f;
            }
        }
    }

    private void predict() {
        if (lag < 0) return;
        // The echo's first sound can fall between blocks, so take the louder neighbour
        float[] a = sentPower[(now - lag + 1 + PAST) % PAST];
        float[] b = sentPower[(now - lag + 2 + PAST) % PAST];
        float[] c = sentPower[(now - lag + PAST) % PAST];
        for (int k = 0; k < bins; k++) {
            smear[k] = Math.max(smear[k] * TAIL, Math.max(a[k], Math.max(b[k], c[k])));
        }
        for (int i = 0; i < BANDS; i++) {
            float echo = 0, mic = 0;
            for (int k = edge[i]; k < edge[i + 1]; k++) {
                echo += smear[k];
                mic += power[k];
            }
            if (echo < 1e-3f) continue;
            // The mic holds echo plus voice, so the quiet moments reveal the echo alone
            float seen = (float) Math.log(mic / echo);
            back[i] += seen < back[i] ? -0.06f : 0.03f;
            back[i] = Math.max(-12, Math.min(1.5f, back[i]));
        }
    }

    private final float[] lift = new float[BANDS];

    private void shape(float strength) {
        float floor = (float) Math.pow(10, -1.6 * strength); // down to -32 dB
        float push = 1 + 5 * strength;
        for (int b = 0; b < BANDS; b++) lift[b] = (float) Math.exp(back[b]) * push;
        for (int k = 0; k < bins; k++) {
            float want = 1;
            if (lag >= 0 && strength > 0) {
                float echo = smear[k] * lift[bandOf[k]];
                want = Math.max(floor, 1 - echo / power[k]);
            }
            gain[k] += (want - gain[k]) * (want > gain[k] ? 0.6f : 0.5f);
        }
    }

    private void fft(boolean inverse) {
        int n = size;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len / 2, step = n / len;
            for (int i = 0; i < n; i += len) {
                for (int j = 0; j < half; j++) {
                    float wr = cos[j * step], wi = inverse ? sin[j * step] : -sin[j * step];
                    int p = i + j, q = p + half;
                    float xr = re[q] * wr - im[q] * wi, xi = re[q] * wi + im[q] * wr;
                    re[q] = re[p] - xr;
                    im[q] = im[p] - xi;
                    re[p] += xr;
                    im[p] += xi;
                }
            }
        }
        if (inverse) for (int i = 0; i < n; i++) re[i] /= n;
    }
}
