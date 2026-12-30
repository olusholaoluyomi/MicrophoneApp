package com.simplepa.phonemic;

public class VoiceFilterTest {
    static float peak(double hz, double amp, float gain) {
        VoiceFilter f = new VoiceFilter(48000, 120);
        short[] b = new short[480];
        float p = 0;
        for (int block = 0; block < 100; block++) {
            for (int i = 0; i < 480; i++) {
                b[i] = (short) (amp * 32767 * Math.sin(2 * Math.PI * hz * (block * 480 + i) / 48000));
            }
            float v = f.process(b, 480, gain);
            if (block > 50) p = Math.max(p, v);
        }
        return p;
    }

    static void check(String name, boolean ok, float v) {
        System.out.println((ok ? "PASS " : "FAIL ") + name + " " + v);
        if (!ok) System.exit(1);
    }

    public static void main(String[] a) {
        float v = peak(1000, 0.3, 1);
        check("speech passes unchanged", Math.abs(v - 0.3) < 0.01, v);
        v = peak(40, 0.3, 1);
        check("rumble is cut", v < 0.05, v);
        v = peak(1000, 1.0, 4);
        check("loud input is limited", v > 0.9 && v <= 1.0, v);
        v = peak(1000, 0.5, 0);
        check("zero level is silent", v == 0, v);
    }
}
