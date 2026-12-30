package com.simplepa.phonemic;

/**
 * Holds mic blocks between the capture and playback threads, so a pause in one does not
 * break the other. If delay builds up, it is removed by skipping quiet blocks between words.
 */
final class BlockQueue {
    static final int RELAXED = 4;    // 40 ms waiting is normal
    static final int CAPACITY = 40;  // 400 ms: past this, delay is worse than a skip

    private final short[][] blocks;
    private int head, count;
    private boolean closed;
    private float loud;
    int skippedQuiet, skippedLoud;

    BlockQueue(int blockSize) {
        blocks = new short[CAPACITY][blockSize];
    }

    synchronized void put(short[] b) {
        if (count == CAPACITY) {
            head = (head + 1) % CAPACITY;
            count--;
            skippedLoud++;
        }
        System.arraycopy(b, 0, blocks[(head + count) % CAPACITY], 0, b.length);
        count++;
        notifyAll();
    }

    /** Waits for the next block. Returns false once closed. */
    synchronized boolean take(short[] out) throws InterruptedException {
        while (true) {
            while (count == 0 && !closed) wait();
            if (closed) return false;
            short[] b = blocks[head];
            head = (head + 1) % CAPACITY;
            count--;
            float peak = 0;
            for (short s : b) peak = Math.max(peak, Math.abs(s));
            loud = Math.max(peak, loud * 0.995f);
            if (count >= RELAXED && peak < loud * 0.04f) {
                skippedQuiet++;
                continue;
            }
            System.arraycopy(b, 0, out, 0, b.length);
            return true;
        }
    }

    synchronized int size() {
        return count;
    }

    synchronized void close() {
        closed = true;
        notifyAll();
    }
}
