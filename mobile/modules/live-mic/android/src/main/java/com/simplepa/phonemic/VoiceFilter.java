package com.simplepa.phonemic;

/** Cuts low rumble, applies gain, and softly limits peaks. No Android classes, so it can be tested anywhere. */
final class VoiceFilter {
    private static final float KNEE = 0.7f;

    private final double b0, b1, b2, a1, a2;
    private double x1, x2, y1, y2;

    VoiceFilter(int sampleRate, double cutoffHz) {
        double w = 2 * Math.PI * cutoffHz / sampleRate;
        double cos = Math.cos(w);
        double alpha = Math.sin(w) / (2 * Math.sqrt(0.5));
        double a0 = 1 + alpha;
        b0 = (1 + cos) / 2 / a0;
        b1 = -(1 + cos) / a0;
        b2 = b0;
        a1 = -2 * cos / a0;
        a2 = (1 - alpha) / a0;
    }

    /** Processes samples in place and returns the output peak from 0 to 1. */
    float process(short[] buf, int count, float gain) {
        float peak = 0;
        for (int i = 0; i < count; i++) {
            double x = buf[i] / 32768.0;
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;

            double v = y * gain;
            double mag = Math.abs(v);
            if (mag > KNEE) {
                mag = KNEE + (1 - KNEE) * Math.tanh((mag - KNEE) / (1 - KNEE));
                v = v < 0 ? -mag : mag;
            }
            if (mag > peak) peak = (float) mag;
            buf[i] = (short) Math.round(v * 32767);
        }
        return peak;
    }
}
