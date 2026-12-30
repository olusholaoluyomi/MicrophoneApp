package com.simplepa.phonemic;

import java.io.File;
import java.util.*;
import javax.sound.sampled.*;

/** Checks the queue between the mic and speaker threads with uneven clocks. */
public class SpeechTest {
    static short[] load(String f) throws Exception {
        AudioInputStream in = AudioSystem.getAudioInputStream(new File(f));
        byte[] b = in.readAllBytes();
        short[] s = new short[b.length / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((b[2 * i] & 255) | b[2 * i + 1] << 8);
        return s;
    }

    public static void main(String[] a) throws Exception {
        short[] voice = load(a[0]);
        int block = 220; // 10 ms at 22050 Hz
        boolean ok = true;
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
