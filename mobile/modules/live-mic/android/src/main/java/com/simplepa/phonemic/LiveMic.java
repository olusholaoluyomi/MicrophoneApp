package com.simplepa.phonemic;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Process;

import java.lang.reflect.Method;

/** One live session: phone microphone in, selected speaker out. Capture has its own thread. */
public final class LiveMic extends Thread {
    public interface Listener {
        /** Called on an audio thread. error is null after a normal stop. */
        void onEnded(LiveMic session, String error);
    }

    private static final int START_MS = 80;   // sound kept ready for the speaker
    private static final int STEP_MS = 40;    // added each time the speaker still runs dry
    private static final int MAX_MS = 400;

    private final AudioDeviceInfo input;
    private final AudioDeviceInfo output;
    private final int preferredRate;
    private final Listener listener;

    private volatile boolean running = true;
    private volatile float gain;
    private volatile float guard;
    private volatile String captureError;
    private volatile int bufferMs;
    private volatile int gaps;
    private volatile int echoMs = -1;
    private volatile int volume = 100;
    private volatile float level;

    public LiveMic(AudioDeviceInfo input, AudioDeviceInfo output, int preferredRate,
            float gain, float guard, Listener listener) {
        super("live-mic-out");
        this.input = input;
        this.output = output;
        this.preferredRate = preferredRate;
        this.gain = gain;
        this.guard = guard;
        this.listener = listener;
    }

    public void setGain(float value) {
        gain = value;
    }

    public void setGuard(float value) {
        guard = value;
    }

    public float level() {
        return level;
    }

    /** Short text for troubleshooting. */
    public String health() {
        return "Echo " + (echoMs < 0 ? "?" : echoMs) + " ms, volume " + volume + "%, gaps " + gaps;
    }

    public void finish() {
        running = false;
    }

    @Override
    public void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        String error = null;
        AudioRecord record = null;
        AudioTrack track = null;
        BlockQueue queue = null;
        Thread capture = null;
        try {
            int rate = 0;
            for (int r : new int[]{preferredRate, 48000, 44100}) {
                if (r <= 0) continue;
                record = openRecord(r);
                rate = r;
                if (record != null) break;
            }
            if (record == null) throw new IllegalStateException("Microphone not available");
            if (input != null) record.setPreferredDevice(input);

            track = openTrack(rate);
            track.setPreferredDevice(output);
            int perMs = rate / 1000;
            int min = AudioTrack.getMinBufferSize(rate,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) / 2;
            int frames = resize(track, Math.max(min, START_MS * perMs));
            bufferMs = frames / perMs;

            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Another app is using the mic");
            }
            int block = rate / 100; // 10 ms
            queue = new BlockQueue(block);
            capture = capture(record, queue, block);
            capture.start();

            // A full buffer of silence first, so the speaker never starts empty
            short[] buf = new short[block];
            track.play();
            for (int sent = 0; sent + block <= frames; sent += block) write(track, buf);

            VoiceFilter filter = new VoiceFilter(rate, 120);
            EchoRemover echo = new EchoRemover(rate);
            HowlBreaker howl = new HowlBreaker();
            int seen = underruns(track);
            int sinceCheck = 0;
            while (running && queue.take(buf)) {
                float strength = guard, wanted = gain;
                echo.clean(buf, strength);
                float safe = echo.safeGain(wanted, strength);
                level = filter.process(buf, block, safe);
                howl.process(buf);
                echo.sent(buf);
                write(track, buf);
                if (++sinceCheck >= 25) {
                    sinceCheck = 0;
                    echoMs = echo.delayMs();
                    volume = Math.round(howl.percent() * (wanted > 0 ? safe / wanted : 1));
                    int now = underruns(track);
                    if (now > seen) {
                        gaps += now - seen;
                        if (bufferMs < MAX_MS) {
                            bufferMs = resize(track, bufferMs * perMs + STEP_MS * perMs) / perMs;
                        }
                    }
                    seen = now;
                }
            }
            error = captureError;
        } catch (InterruptedException e) {
            error = null;
        } catch (RuntimeException e) {
            error = e.getMessage() == null ? "Sound could not start" : e.getMessage();
        } finally {
            running = false;
            level = 0;
            if (queue != null) queue.close();
            if (record != null) {
                try { record.stop(); } catch (IllegalStateException ignored) { }
            }
            if (capture != null) {
                try { capture.join(1000); } catch (InterruptedException ignored) { }
            }
            if (record != null) record.release();
            if (track != null) {
                try { track.pause(); track.flush(); } catch (IllegalStateException ignored) { }
                track.release();
            }
        }
        listener.onEnded(this, error);
    }

    private Thread capture(final AudioRecord record, final BlockQueue queue, final int block) {
        return new Thread("live-mic-in") {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                short[] b = new short[block];
                int have = 0;
                while (running) {
                    int n = record.read(b, have, block - have);
                    if (n < 0) {
                        if (running) captureError = "Microphone stopped";
                        break;
                    }
                    have += n;
                    if (have == block) {
                        queue.put(b);
                        have = 0;
                    }
                }
                queue.close();
            }
        };
    }

    private void write(AudioTrack track, short[] b) {
        int done = 0;
        while (running && done < b.length) {
            int w = track.write(b, done, b.length - done);
            if (w <= 0) throw new IllegalStateException("Speaker connection lost");
            done += w;
        }
    }

    private static AudioTrack openTrack(int rate) {
        int min = AudioTrack.getMinBufferSize(rate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) throw new IllegalStateException("Speaker not available");
        // Android 7+ opens a large buffer and uses only part of it. Android 6 cannot, so stays moderate.
        int ms = android.os.Build.VERSION.SDK_INT >= 24 ? MAX_MS + STEP_MS : 160;
        AudioTrack t = new AudioTrack(
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                new AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                Math.max(min, rate / 1000 * ms * 2),
                AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        if (t.getState() != AudioTrack.STATE_INITIALIZED) {
            t.release();
            throw new IllegalStateException("Speaker not available");
        }
        return t;
    }

    private static AudioRecord openRecord(int rate) {
        int min = AudioRecord.getMinBufferSize(rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return null;
        AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min * 2, rate / 1000 * 200 * 2));
        if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
        r.release();
        return null;
    }

    // These two public calls exist from Android 7 and are looked up by name, as the build uses API 23.

    /** Sets how much of the buffer is used, in frames, and returns what the phone accepted. */
    private static int resize(AudioTrack track, int frames) {
        try {
            Method m = AudioTrack.class.getMethod("setBufferSizeInFrames", int.class);
            int got = (Integer) m.invoke(track, frames);
            if (got > 0) return got;
        } catch (ReflectiveOperationException ignored) { }
        try {
            return (Integer) AudioTrack.class.getMethod("getBufferSizeInFrames").invoke(track);
        } catch (ReflectiveOperationException e) {
            return track.getSampleRate() / 1000 * 160;
        }
    }

    private static int underruns(AudioTrack track) {
        try {
            return (Integer) AudioTrack.class.getMethod("getUnderrunCount").invoke(track);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }
}
