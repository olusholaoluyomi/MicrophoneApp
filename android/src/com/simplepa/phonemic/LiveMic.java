package com.simplepa.phonemic;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Process;

/** One live session: phone microphone in, selected speaker out. */
final class LiveMic extends Thread {
    interface Listener {
        /** Called on the audio thread. error is null after a normal stop. */
        void onEnded(LiveMic session, String error);
    }

    private final AudioDeviceInfo input;
    private final AudioDeviceInfo output;
    private final Listener listener;

    private volatile boolean running = true;
    private volatile float gain;
    private volatile float guard;
    volatile float level;

    LiveMic(AudioDeviceInfo input, AudioDeviceInfo output, float gain, float guard, Listener listener) {
        super("live-mic");
        this.input = input;
        this.output = output;
        this.gain = gain;
        this.guard = guard;
        this.listener = listener;
    }

    void setGain(float value) {
        gain = value;
    }

    void setGuard(float value) {
        guard = value;
    }

    void finish() {
        running = false;
    }

    @Override
    public void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        String error = null;
        AudioRecord record = null;
        AudioTrack track = null;
        try {
            int rate = 48000;
            record = openRecord(rate);
            if (record == null) {
                rate = 44100;
                record = openRecord(rate);
            }
            if (record == null) throw new IllegalStateException("The microphone is not available.");
            if (input != null) record.setPreferredDevice(input);

            int minOut = AudioTrack.getMinBufferSize(rate,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minOut <= 0) throw new IllegalStateException("The speaker output is not available.");
            track = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    minOut, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                throw new IllegalStateException("The speaker output is not available.");
            }
            track.setPreferredDevice(output);

            VoiceFilter filter = new VoiceFilter(rate, 120);
            EchoGuard echo = new EchoGuard();
            short[] buf = new short[rate / 100]; // 10 ms
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Another app is using the microphone.");
            }
            track.play();

            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n < 0) throw new IllegalStateException("The microphone stopped working.");
                echo.process(buf, n, guard);
                level = filter.process(buf, n, gain);
                int done = 0;
                while (running && done < n) {
                    int w = track.write(buf, done, n - done);
                    if (w <= 0) throw new IllegalStateException("The speaker connection was lost.");
                    done += w;
                }
            }
        } catch (RuntimeException e) {
            error = e.getMessage() == null ? "Audio could not start." : e.getMessage();
        } finally {
            level = 0;
            if (record != null) {
                try { record.stop(); } catch (IllegalStateException ignored) { }
                record.release();
            }
            if (track != null) {
                try { track.pause(); track.flush(); } catch (IllegalStateException ignored) { }
                track.release();
            }
        }
        listener.onEnded(this, error);
    }

    private static AudioRecord openRecord(int rate) {
        int min = AudioRecord.getMinBufferSize(rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return null;
        AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2);
        if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
        r.release();
        return null;
    }
}
