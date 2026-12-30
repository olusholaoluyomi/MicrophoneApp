package com.simplepa.phonemic;

import java.io.File;
import java.util.*;
import javax.sound.sampled.*;

/** Runs real generated speech through the guard, with and without a loudspeaker echo. */
public class SpeechTest {
    static short[] load(String f) throws Exception {
        AudioInputStream in = AudioSystem.getAudioInputStream(new File(f));
        byte[] b = in.readAllBytes();
        short[] s = new short[b.length / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((b[2 * i] & 255) | b[2 * i + 1] << 8);
        return s;
    }
    static double rms(short[] b) { double s = 0; for (short x : b) s += (double) x * x; return Math.sqrt(s / b.length); }

    public static void main(String[] a) throws Exception {
        short[] voice = load(a[0]);
        int block = 220; // 10 ms at 22050 Hz
        boolean ok = true;
        double max = 0;
        for (int i = 0; i + block <= voice.length; i += block) max = Math.max(max, rms(Arrays.copyOfRange(voice, i, i + block)));
        for (float strength : new float[]{0, 0.3f, 0.6f, 1}) {
            EchoGuard g = new EchoGuard();
            int spoken = 0, cut = 0;
            for (int i = 0; i + block <= voice.length; i += block) {
                short[] b = Arrays.copyOfRange(voice, i, i + block);
                boolean speech = rms(b) > max * 0.03;
                float gain = g.process(b, block, strength);
                if (speech) { spoken++; if (gain < 0.7f) cut++; }
            }
            double pc = 100.0 * cut / spoken;
            System.out.printf("guard %.0f%%: %.1f%% of speech turned down%n", strength * 100, pc);
            if (strength <= 0.6f && pc > 2) ok = false;
        }
        for (float strength : new float[]{0, 0.3f, 0.6f, 1}) {
            EchoGuard g = new EchoGuard();
            int delay = 25, blocks = voice.length / block + 300;
            List<short[]> out = new ArrayList<>();
            double tail = 0;
            for (int i = 0; i < blocks; i++) {
                short[] b = new short[block];
                for (int k = 0; k < block; k++) {
                    int at = i * block + k;
                    double v = at < voice.length ? voice[at] * 0.5 : 0;
                    if (i >= delay) v += 0.45 * out.get(i - delay)[k];
                    b[k] = (short) Math.max(-32767, Math.min(32767, v));
                }
                g.process(b, block, strength);
                out.add(b);
                if (i * block > voice.length) tail += rms(b) * rms(b);
            }
            System.out.printf("guard %.0f%%: echo left after speech %.0f%n", strength * 100, Math.sqrt(tail));
        }

        // Mic and speaker clocks that differ by 0.5%, plus random stalls: does the queue stay healthy?
        BlockQueue q = new BlockQueue(block);
        Random r = new Random(4);
        double play = 0; int worst = 0, taken = 0;
        short[] out = new short[block];
        for (int i = 0; i < 60000; i++) {
            int at = (i % (voice.length / block)) * block;
            q.put(Arrays.copyOfRange(voice, at, at + block));
            play += 0.995;
            if (r.nextInt(500) == 0) play -= 8;       // an 80 ms stall
            while (play >= 1 && q.size() > BlockQueue.RELAXED) { q.take(out); play--; taken++; }
            if (play > 1) play = 1;
            worst = Math.max(worst, q.size());
        }
        System.out.printf("10 minutes, bad clocks: longest wait %d ms, words skipped %d, pauses trimmed %d%n",
                worst * 10, q.skippedLoud, q.skippedQuiet);
        ok &= q.skippedLoud == 0;
        System.out.println(ok ? "PASS speech" : "FAIL speech");
        if (!ok) System.exit(1);
    }
}
