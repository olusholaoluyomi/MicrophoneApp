package com.simplepa.phonemic;

import java.util.*;

/** Speech in a simulated room: Bluetooth delay, reverb, room noise, speaker feeding back into the mic. */
public class RoomTest {
    static final int R = 22050, B = 220;

    /** Returns {echo in pauses dB, voice match dB, voice level dB, found delay ms}, measured from second `from`. */
    static double[] run(short[] v, int delayMs, double loop, double rt, float strength, double from, long seed) {
        Random r = new Random(seed);
        int len = (int) (R * rt), d = R * delayMs / 1000;
        double[] h = new double[len]; double e = 0;
        for (int i = 0; i < len; i++) { h[i] = r.nextGaussian() * Math.exp(-6.9 * i / len) * (i == 0 ? 6 : 1); e += h[i] * h[i]; }
        for (int i = 0; i < len; i++) h[i] *= loop / Math.sqrt(e);
        // sparse taps keep the test quick while staying dense enough to smear
        int[] tap = new int[220]; double[] w = new double[220]; double we = 0;
        for (int i = 0; i < 220; i++) { tap[i] = i == 0 ? 0 : (int) (len * Math.pow(r.nextDouble(), 1.5)); w[i] = h[tap[i]]; we += w[i] * w[i]; }
        for (int i = 0; i < 220; i++) w[i] = loop == 0 ? 0 : w[i] * loop / Math.sqrt(we);

        EchoRemover x = strength >= 0 ? new EchoRemover(R) : null;
        HowlBreaker hb = new HowlBreaker(); VoiceFilter f = new VoiceFilter(R, 120), fc = new VoiceFilter(R, 120);
        int n = v.length / B * B;
        double[] out = new double[n]; double[] clean = new double[n];
        short[] m = new short[B], c = new short[B];
        for (int i = 0; i < n; i += B) {
            for (int k = 0; k < B; k++) {
                double s = v[i + k] * 0.6, y = s + r.nextGaussian() * 12;
                for (int t = 0; t < 220; t++) { int at = i + k - d - tap[t]; if (at >= 0) y += w[t] * out[at]; }
                m[k] = (short) Math.max(-32768, Math.min(32767, y)); c[k] = (short) s;
            }
            if (x != null) x.clean(m, strength);
            f.process(m, B, x == null ? 1 : x.safeGain(1, strength)); fc.process(c, B, 1);
            if (x != null) { hb.process(m); x.sent(m); }
            for (int k = 0; k < B; k++) { out[i + k] = m[k]; clean[i + k] = c[k]; }
        }
        int shift = x == null ? 0 : B; // the remover's own 10 ms
        double top = 0;
        double[] pw = new double[n / B];
        for (int b = 0; b < n / B; b++) { for (int k = 0; k < B; k++) pw[b] += clean[b * B + k] * clean[b * B + k]; top = Math.max(top, pw[b]); }
        double pause = 0, voice = 0, sig = 0, err = 0, kept = 0; int np = 0, nv = 0;
        for (int b = (int) (from * 100) + 2; b < n / B - 1; b++) {
            double o = 0, q = 0, er = 0;
            for (int k = 0; k < B; k++) { double a = out[b * B + k + shift], z = clean[b * B + k]; o += a * a; q += z * z; er += (a - z) * (a - z); }
            if (pw[b] < top * 1e-5 && pw[b - 1] < top * 1e-5) { pause += o; np++; }
            else if (pw[b] > top * 1e-3) { voice += o; sig += q; err += er; nv++; }
        }
        return new double[]{10 * Math.log10(pause / np / (sig / nv)), 10 * Math.log10(sig / err), 10 * Math.log10(voice / sig), x == null ? 0 : x.delayMs(), x == null ? 0 : x.returning(), hb.percent()};
    }

    public static void main(String[] a) throws Exception {
        short[] v = SpeechTest.load(a[0]);
        System.out.println(v.length / R + " s of speech");
        boolean ok = true;
        double worst = 99;
        for (int delay : new int[]{150, 220, 330, 480}) for (double loop : new double[]{0.25, 0.5, 0.7}) {
            double[] off = run(v, delay, loop, 0.35, -1, 8, 5);
            StringBuilder s = new StringBuilder(String.format("delay %d loop %.2f | off echo %.1f match %.1f", delay, loop, off[0], off[1]));
            for (float g : new float[]{0.3f, 0.6f, 1}) {
                double[] on = run(v, delay, loop, 0.35, g, 8, 5);
                s.append(String.format(" | %.0f%%: echo %.1f match %.1f level %.1f (%.0f ms, ret %.2f, vol %.0f)", g * 100, on[0], on[1], on[2], on[3], on[4], on[5]));
                if (g == 0.6f) worst = Math.min(worst, -on[0]);
            }
            System.out.println(s);
        }
        double[] none = run(v, 220, 0, 0.35, 0.6f, 8, 5);
        System.out.printf("no echo in room: voice match %.1f dB, level %.1f dB%n", none[1], none[2]);
        System.out.printf("echo left at 60%%, worst room: %.1f dB below the voice%n", worst);
        for (double from : new double[]{1, 2, 4}) {
            double[] q = run(v, 220, 0.25, 0.35, 0.6f, from, 5);
            System.out.printf("from second %.0f: echo %.1f dB, delay found %.0f ms%n", from, q[0], q[3]);
        }
        ok = worst > 18 && none[2] > -0.7;
        System.out.println(ok ? "PASS room" : "FAIL room");
        if (!ok) System.exit(1);
    }
}
