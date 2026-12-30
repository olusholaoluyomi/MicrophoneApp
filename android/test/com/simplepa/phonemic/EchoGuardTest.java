package com.simplepa.phonemic;

/** Simulates speech bursts through a delayed loudspeaker heard by the mic again. */
public class EchoGuardTest {
    static double[] run(int delayBlocks, double coupling, float strength) {
        java.util.Random r = new java.util.Random(1);
        EchoGuard g = new EchoGuard();
        int blocks = 500;
        short[][] out = new short[blocks][];
        double speech = 0, kept = 0, echo = 0;
        for (int b = 0; b < blocks; b++) {
            boolean talking = b < 200;              // 2 s speech, then 3 s silence
            double syll = talking ? 0.12 + 0.13 * Math.abs(Math.sin(b * Math.PI / 20)) : 0;
            short[] m = new short[480];
            for (int i = 0; i < 480; i++) {
                double v = syll * r.nextGaussian() * 0.5 * 32767;
                if (b >= delayBlocks) v += coupling * out[b - delayBlocks][i];
                m[i] = (short) Math.max(-32767, Math.min(32767, v));
            }
            double before = e(m);
            g.process(m, 480, strength);
            out[b] = m;
            if (talking) { speech += before; kept += e(m); } else echo += e(m);
        }
        return new double[]{kept / speech, echo / speech};
    }
    static double e(short[] m) { double s = 0; for (short x : m) s += (double) x * x; return s; }

    public static void main(String[] a) {
        boolean ok = true;
        for (int d : new int[]{15, 25, 40, 60}) for (double c : new double[]{0.2, 0.35, 0.5}) {
            double[] off = run(d, c, 0), on = run(d, c, 0.6f);
            System.out.printf("delay %d ms, return %.0f%%: echo after speech off %.4f on %.4f, speech kept %.0f%%%n",
                    d * 10, c * 100, off[1], on[1], on[0] * 100);
            ok &= on[1] < off[1] * 0.35 && on[0] > 0.85;
        }
        System.out.println(ok ? "PASS echo guard" : "FAIL echo guard");
        if (!ok) System.exit(1);
    }
}
