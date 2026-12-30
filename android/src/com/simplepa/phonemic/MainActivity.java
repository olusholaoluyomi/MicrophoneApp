package com.simplepa.phonemic;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;

public class MainActivity extends Activity implements LiveMic.Listener, StageView.Host {
    private static final int ASK_MIC = 1;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private StageView stage;
    private LiveMic session;
    private AudioDeviceInfo sessionOutput;

    private final AudioManager.OnAudioFocusChangeListener focus =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int change) {
                    if (session != null && (change == AudioManager.AUDIOFOCUS_LOSS
                            || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)) {
                        stopLive("Another app took the sound");
                    }
                }
            };

    private final AudioDeviceCallback devices = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            refresh();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            if (session != null) {
                for (AudioDeviceInfo d : removed) {
                    if (d.getId() == sessionOutput.getId()) {
                        // Never fall back to the phone's own speaker: it would howl.
                        stopLive("Speaker disconnected");
                        return;
                    }
                }
            }
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        stage = new StageView(this, this);
        if (state != null) stage.scene.skipIntro();
        stage.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        setContentView(stage);
        audio.registerAudioDeviceCallback(devices, ui);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStop() {
        // Android silences the mic for apps that are off screen, so stop cleanly.
        if (session != null) stopLive("Paused");
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        audio.unregisterAudioDeviceCallback(devices);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onTalk() {
        if (session != null) {
            stopLive("");
        } else if (bluetoothSpeaker() == null) {
            onSpeaker();
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC);
        } else {
            startLive();
        }
    }

    @Override
    public void onSpeaker() {
        open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
    }

    @Override
    public void onLevels(float gain, float guard) {
        if (session != null) {
            session.setGain(gain);
            session.setGuard(guard);
        }
    }

    @Override
    public float liveLevel() {
        return session == null ? 0 : session.level();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (code != ASK_MIC || results.length == 0) return;
        if (results[0] == PackageManager.PERMISSION_GRANTED) {
            stage.note("");
        } else {
            stage.note("Allow the microphone");
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                // Android will not ask again, so go to where it can be switched on.
                open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        }
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            stage.note("Open your phone's Settings");
        }
    }

    private void startLive() {
        AudioDeviceInfo out = bluetoothSpeaker();
        if (audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stage.note("Sound is busy. Try again");
            return;
        }
        stage.note("");
        sessionOutput = out;
        session = new LiveMic(builtInMic(), out, outputRate(), stage.gain(), stage.guard(), this);
        session.start();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
    }

    private void stopLive(String why) {
        if (session != null) session.finish();
        session = null;
        sessionOutput = null;
        audio.abandonAudioFocus(focus);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        stage.note(why);
        refresh();
    }

    @Override
    public void onEnded(final LiveMic ended, final String error) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (session == ended) stopLive(error == null ? "" : error);
            }
        });
    }

    private int outputRate() {
        String s = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
        try {
            return s == null ? 48000 : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 48000;
        }
    }

    @Override
    public void onHealth() {
        stage.note(session == null ? "Go live, then hold here" : session.health());
    }

    private void refresh() {
        AudioDeviceInfo out = bluetoothSpeaker();
        stage.show(session != null ? Scene.LIVE : out != null ? Scene.READY : Scene.CONNECT,
                out == null ? "" : String.valueOf(out.getProductName()));
    }

    private AudioDeviceInfo bluetoothSpeaker() {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            // 26 and 27 are the Bluetooth LE headset and speaker types on newer Android versions.
            if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 || t == 27) return d;
        }
        return null;
    }

    private AudioDeviceInfo builtInMic() {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return d;
        }
        return null;
    }
}
