package com.simplepa.phonemic;

import android.content.Context;
import android.graphics.Canvas;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.SeekBar;

/** Draws the scene and places invisible standard controls over it for touch and screen readers. */
final class StageView extends ViewGroup {
    interface Host {
        void onTalk();
        void onSpeaker();
        void onHealth();
        void onLevels(float gain, float guard);
        float liveLevel();
    }

    final Scene scene = new Scene();
    private final Host host;
    private final CanvasPen pen = new CanvasPen();
    private final View talk, chip;
    private final SeekBar mic, echo;
    private Geometry geo;
    private int il, it, ir, ib;
    private long last;

    StageView(Context context, Host host) {
        super(context);
        this.host = host;
        setWillNotDraw(false);
        scene.calm = Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1) == 0;
        scene.textScale = Math.min(1.3f, getResources().getConfiguration().fontScale);

        chip = new Target(context);
        chip.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                StageView.this.host.onSpeaker();
            }
        });
        chip.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                StageView.this.host.onHealth();
                return true;
            }
        });
        talk = new Target(context);
        talk.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                StageView.this.host.onTalk();
            }
        });
        talk.setOnTouchListener(new Squeeze());
        mic = bar(context, 0, "Mic level", 400, 100);
        echo = bar(context, 1, "Echo guard", 100, 30);
        addView(chip);
        addView(talk);
        addView(mic);
        addView(echo);
    }

    /** Lets the blob be pressed, pulled and flicked. A short press counts as a tap. */
    private final class Squeeze implements OnTouchListener {
        private float x, y;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            float d = getResources().getDisplayMetrics().density;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x = e.getX();
                    y = e.getY();
                    scene.pullX = scene.pullY = 0;
                    scene.pressed = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    scene.pullX = (e.getX() - x) / d;
                    scene.pullY = (e.getY() - y) / d;
                    break;
                case MotionEvent.ACTION_UP:
                    scene.pressed = false;
                    if (Math.hypot(scene.pullX, scene.pullY) < 24) v.performClick();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    scene.pressed = false;
                    break;
                default:
                    break;
            }
            return true;
        }
    }

    float gain() {
        return mic.getProgress() / 100f;
    }

    float guard() {
        return echo.getProgress() / 100f;
    }

    void show(int mode, String speaker) {
        if ((mode == Scene.LIVE) != (scene.mode == Scene.LIVE)) scene.burst();
        scene.mode = mode;
        scene.speaker = speaker;
        talk.setContentDescription(mode == Scene.LIVE ? "Stop talking"
                : mode == Scene.READY ? "Start talking" : "Connect a Bluetooth speaker");
        chip.setContentDescription(mode == Scene.CONNECT ? "No speaker. Open Bluetooth settings"
                : "Connected to " + speaker + ". Open Bluetooth settings");
        invalidate();
    }

    void note(String s) {
        scene.note(s);
        if (!s.isEmpty()) announceForAccessibility(s);
        invalidate();
    }

    private SeekBar bar(Context context, final int index, String name, int max, int value) {
        final SeekBar b = new GhostBar(context);
        int pad = Math.round(Scene.BAR_PAD * getResources().getDisplayMetrics().density);
        b.setContentDescription(name);
        b.setBackground(null);
        b.setPadding(pad, 0, pad, 0);
        b.setMax(max);
        b.setProgress(value);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private int notch = -1;

            @Override
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                float f = v / (float) s.getMax();
                if (index == 0) scene.mic = f;
                else scene.echo = f;
                int n = Math.round(f * 30);
                // No buzzing while live: the mic would pick it up
                if (n != notch && scene.mode != Scene.LIVE) {
                    s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                notch = n;
                StageView.this.host.onLevels(gain(), guard());
                StageView.this.invalidate();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                scene.dragging = index;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                scene.dragging = -1;
            }
        });
        return b;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (scene.inIntro() && e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            scene.skipIntro();
            return true;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true;
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets in) {
        il = in.getSystemWindowInsetLeft();
        it = in.getSystemWindowInsetTop();
        ir = in.getSystemWindowInsetRight();
        ib = in.getSystemWindowInsetBottom();
        requestLayout();
        return in;
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
        setMeasuredDimension(w, h);
        geo = new Geometry(w, h, il, it, ir, ib, getResources().getDisplayMetrics().density);
        place(false);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        place(true);
    }

    private void place(boolean now) {
        float r = geo.blobR * 1.1f;
        fit(talk, new float[]{geo.blobX - r, geo.blobY - r, geo.blobX + r, geo.blobY + r}, now);
        fit(chip, geo.chip, now);
        fit(mic, geo.micBar, now);
        fit(echo, geo.echoBar, now);
    }

    private static void fit(View v, float[] r, boolean now) {
        int l = Math.round(r[0]), t = Math.round(r[1]);
        int w = Math.max(0, Math.round(r[2]) - l), h = Math.max(0, Math.round(r[3]) - t);
        if (now) {
            v.layout(l, t, l + w, t + h);
        } else {
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (geo == null) return;
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : (now - last) / 1e9f;
        last = now;
        scene.level = host.liveLevel();
        scene.step(dt);
        pen.c = c;
        scene.draw(pen, geo);
        postInvalidateOnAnimation();
    }

    private static final class Target extends View {
        Target(Context c) {
            super(c);
            setFocusable(true);
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return Button.class.getName();
        }
    }

    /** A real SeekBar whose look is drawn by the scene. */
    private static final class GhostBar extends SeekBar {
        GhostBar(Context c) {
            super(c);
        }

        @Override
        protected synchronized void onDraw(Canvas c) { }
    }
}
