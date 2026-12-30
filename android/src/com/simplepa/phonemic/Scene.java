package com.simplepa.phonemic;

/** Everything on screen: movement and drawing. No Android classes. */
final class Scene {
    static final int CONNECT = 0, READY = 1, LIVE = 2;
    static final float BAR_PAD = 14;
    static final float INTRO = 1.55f;

    private static final int INK = 0xFF171717, TILE = 0xFF2A2A2A, LIME = 0xFFAEF880, WHITE = 0xFFFFFFFF;
    private static final int[] BACKDROP = {0xFFE2A862, 0xFF9ED462, 0xFF80A076};
    private static final int BARS = 11, TICKS = 31;

    // Set by the app
    int mode = CONNECT;
    float level;
    String speaker = "";
    float mic = 0.25f, echo = 0.3f;
    int dragging = -1;             // 0 mic level, 1 echo guard
    boolean pressed;
    float pullX, pullY;            // finger offset from where it went down
    boolean calm;                  // the phone's "remove animations" setting
    float textScale = 1;

    private float clock, intro, env, liveFor;
    private final Spring scale = new Spring(0, 170, 13);
    private final Spring px = new Spring(0, 150, 11), py = new Spring(0, 150, 11);
    private final Spring enter = new Spring(0, 90, 13);
    private final Spring livePart = new Spring(0, 120, 16), readyPart = new Spring(0, 120, 18);
    private final Spring[] grab = {new Spring(0, 260, 18), new Spring(0, 260, 18)};
    private final Spring[] knob = {new Spring(0.25f, 300, 24), new Spring(0.3f, 300, 24)};
    private final float[] bars = new float[BARS];
    private float barClock;
    private final float[] ripple = {9, 9, 9, 9};
    private int nextRipple;
    private float rippleGap;
    private String word = "", oldWord = "";
    private float wordAge = 9, heard = 9, hot;
    private String note = "";
    private float noteLeft;

    static final class Spring {
        float x, v;
        final float k, c;

        Spring(float x, float k, float c) {
            this.x = x;
            this.k = k;
            this.c = c;
        }

        void to(float target, float dt) {
            for (int i = 0; i < 4; i++) {
                v += ((target - x) * k - v * c) * dt / 4;
                x += v * dt / 4;
            }
        }
    }

    boolean inIntro() {
        return intro < INTRO;
    }

    void skipIntro() {
        intro = Math.max(intro, INTRO);
    }

    void note(String s) {
        note = s;
        noteLeft = s.isEmpty() ? 0 : 5;
    }

    /** Sends a wave from the centre, used when the mic turns on or off. */
    void burst() {
        ripple[nextRipple] = 0;
        nextRipple = (nextRipple + 1) % ripple.length;
        scale.v += 2.2f;
    }

    void step(float dt) {
        dt = Math.min(dt, 0.05f);
        clock += calm ? 0 : dt;
        if (calm) skipIntro();
        intro += dt;
        boolean open = intro > INTRO - 0.55f;
        env += (level - env) * (level > env ? 0.45f : 0.09f);
        boolean live = mode == LIVE;

        scale.to(open ? (pressed ? 0.9f : 1) : 0, dt);
        enter.to(open ? 1 : 0, dt);
        px.to(pressed ? soft(pullX) : 0, dt);
        py.to(pressed ? soft(pullY) : 0, dt);
        livePart.to(live ? 1 : 0, dt);
        readyPart.to(mode == CONNECT ? 0 : 1, dt);
        for (int i = 0; i < 2; i++) {
            grab[i].to(dragging == i ? 1 : 0, dt);
            knob[i].to(i == 0 ? mic : echo, dt);
        }

        barClock += dt;
        if (barClock > 0.055f) {
            barClock = 0;
            System.arraycopy(bars, 1, bars, 0, BARS - 1);
            bars[BARS - 1] = live ? env : 0;
        }
        for (int i = 0; i < ripple.length; i++) ripple[i] += dt / 1.3f;
        rippleGap += dt;
        if (live && !calm && env > 0.25f && rippleGap > 0.42f) {
            rippleGap = 0;
            ripple[nextRipple] = 0;
            nextRipple = (nextRipple + 1) % ripple.length;
        }

        liveFor = live ? liveFor + dt : 0;
        heard = env > 0.07f ? 0 : heard + dt;
        hot = live && level > 0.93f ? Math.min(1, hot + dt * 3) : Math.max(0, hot - dt);
        wordAge += dt;
        noteLeft -= dt;
        pickWord();
    }

    private static float soft(float v) {
        return (float) (Math.tanh(v / 260) * 90);
    }

    private void pickWord() {
        if (dragging >= 0) {
            word = dragging == 0 ? "Mic " + Math.round(mic * 400)
                    : echo < 0.005f ? "Echo guard off" : "Echo guard " + Math.round(echo * 100);
            oldWord = "";           // follows the finger directly, no transition
            wordAge = 1;
            return;
        }
        String s;
        boolean voice = false;
        if (mode == CONNECT) s = "Connect";
        else if (mode == READY) s = "Tap";
        else if (liveFor < 1.4f) s = "Live";
        else {
            voice = true;
            s = hot > 0.6f ? "Softer" : heard < 1.6f ? "Lovely" : "Speak";
        }
        if (!s.equals(word) && (!voice || wordAge > 1.3f)) {
            oldWord = word;
            word = s;
            wordAge = 0;
        }
    }

    void draw(Pen p, Geometry g) {
        if (inIntro()) drawIntro(p, g);
        else drawStage(p, g);
    }

    private void drawIntro(Pen p, Geometry g) {
        float d = g.d, r0 = 13 * d;
        p.gradient(g.w, g.h, new int[]{INK, INK});
        float t = intro;
        float reveal = clamp((t - 1.0f) / (INTRO - 1.0f));
        if (t < 0.42f) {
            // A drop of light falls and stretches
            float f = t / 0.42f;
            float y = -r0 + (g.blobY + r0) * f * f;
            float s = 1 + 0.9f * f, half = r0 / (float) Math.sqrt(s);
            p.box(g.blobX - half, y - r0 * s, g.blobX + half, y + r0 * s, half, LIME);
        } else {
            // It lands and splashes into dancing sound pills
            float f = clamp((t - 0.42f) / 0.3f);
            float spread = 1 - (1 - f) * (1 - f) * (1 - f);
            float ring = clamp((t - 0.42f) / 0.55f);
            p.ring(g.blobX, g.blobY, r0 + ring * g.blobR * 1.5f, 3 * d * (1 - ring) + 0.1f,
                    alpha(LIME, 0.7f * (1 - ring)));
            for (int i = -3; i <= 3; i++) {
                float x = g.blobX + i * 24 * d * spread, half = r0 * 0.62f;
                float dance = (float) Math.abs(Math.sin((t - 0.42f) * 9 - Math.abs(i) * 0.75f));
                float tall = half + spread * dance * (64 - Math.abs(i) * 13) * d;
                p.box(x - half, g.blobY - tall, x + half, g.blobY + tall, half, LIME);
            }
        }
        if (reveal > 0) {
            // The colour world opens from the same point
            float far = (float) Math.hypot(g.w, g.h);
            float e = reveal * reveal * (3 - 2 * reveal);
            p.clipCircle(g.blobX, g.blobY, e * far);
            drawStage(p, g);
            p.unclip();
            p.ring(g.blobX, g.blobY, e * far, 10 * d * (1 - reveal) + 0.1f, LIME);
        }
    }

    private void drawStage(Pen p, Geometry g) {
        float d = g.d;
        float big = Math.max(g.w, g.h);
        float liveMix = clamp(livePart.x), readyMix = clamp(readyPart.x);

        // Slow light that brightens with the voice
        p.gradient(g.w, g.h, BACKDROP);
        float t = clock * 0.45f;
        float swell = 1 + env * 0.35f;
        p.glow(g.w * (0.2f + 0.18f * sin(t)), g.h * (0.18f + 0.1f * sin(t * 1.3f + 1)),
                big * 0.42f * swell, alpha(0xFFFFB25E, 0.75f));
        p.glow(g.w * (0.85f + 0.15f * sin(t * 0.8f + 2)), g.h * (0.35f + 0.14f * sin(t * 1.1f)),
                big * 0.45f * swell, alpha(0xFFA6F060, 0.8f));
        p.glow(g.w * (0.35f + 0.25f * sin(t * 0.7f + 4)), g.h * (0.75f + 0.1f * sin(t + 3)),
                big * 0.4f * swell, alpha(0xFF5F8F70, 0.6f));

        float cx = g.blobX + px.x * d, cy = g.blobY + py.x * d;
        float r = g.blobR * Math.max(0, scale.x) * (1 + env * 0.1f);

        for (float age : ripple) {
            if (age < 1) p.ring(cx, cy, r * (1 + age * 1.1f), (1 - age) * 7 * d + 0.1f,
                    alpha(WHITE, 0.55f * (1 - age)));
        }
        // Soft halo, then the body
        p.shape(blob(cx, cy, r * (1.13f + env * 0.12f), 1.6f, 1.7f), alpha(WHITE, 0.22f));
        p.shape(blob(cx, cy, r, 1, 0), mix(mix(0xFF3A3F3A, WHITE, readyMix), INK, liveMix));

        // What is inside the blob
        if (liveMix > 0.02f) {
            float step = r * 1.15f / BARS, half = step * 0.3f;
            for (int i = 0; i < BARS; i++) {
                float shade = 1 - Math.abs(i - BARS / 2) / (float) BARS;
                float tall = half + (float) Math.sqrt(bars[i]) * r * 0.42f * shade * liveMix;
                float x = cx + (i - BARS / 2) * step, y = cy - r * 0.1f;
                p.box(x - half, y - tall, x + half, y + tall, half, alpha(LIME, liveMix));
            }
            float s = r * 0.085f, y = cy + r * 0.6f;
            p.box(cx - s, y - s, cx + s, y + s, s * 0.35f, alpha(WHITE, liveMix));
        }
        float rest = 1 - liveMix, u = r / 30;
        if (rest > 0.02f) {
            micIcon(p, cx, cy, u, alpha(INK, rest * readyMix));
            speakerIcon(p, cx, cy, u, alpha(WHITE, rest * (1 - readyMix)));
        }

        drawWord(p, g);
        drawChip(p, g);
        drawPanel(p, g);
    }

    private float[] blob(float cx, float cy, float r, float wild, float phase) {
        int n = 120;
        float[] xy = new float[n * 2];
        float a = (calm ? 0 : 0.028f + env * 0.1f) * wild;
        float dx = px.v * 0.0011f, dy = py.v * 0.0011f; // smears in the direction it moves
        for (int i = 0; i < n; i++) {
            double q = 2 * Math.PI * i / n;
            double k = 1 + a * (Math.sin(3 * q + clock * 1.7 + phase)
                    + 0.7 * Math.sin(2 * q - clock * 1.2 + phase)
                    + 0.45 * Math.sin(5 * q + clock * 2.6));
            double c = Math.cos(q), s = Math.sin(q);
            double along = c * dx + s * dy;
            k += Math.max(-0.25, Math.min(0.25, along * (along > 0 ? 0.6 : 1)));
            xy[i * 2] = cx + (float) (c * r * k);
            xy[i * 2 + 1] = cy + (float) (s * r * k);
        }
        return xy;
    }

    private void drawWord(Pen p, Geometry g) {
        float d = g.d, show = clamp(enter.x);
        if (noteLeft > 0) {
            float a = clamp(Math.min(noteLeft * 3, (5 - noteLeft) * 6)) * show;
            float size = 16 * d * textScale, max = g.regionW - 72 * d;
            float tw = p.textWidth(note, size);
            if (tw > max) {
                size *= max / tw;
                tw = max;
            }
            float hh = 22 * d;
            p.box(g.blobX - tw / 2 - 20 * d, g.wordY - hh, g.blobX + tw / 2 + 20 * d,
                    g.wordY + hh, hh, alpha(INK, a));
            p.text(note, g.blobX - tw / 2, g.wordY + size * 0.35f, size, alpha(WHITE, a));
            return;
        }
        float f = clamp(wordAge / 0.35f);
        if (f < 1) letters(p, g, oldWord, -f * 26 * d, (1 - f) * (1 - f) * show);
        letters(p, g, word, (1 - f) * (1 - f) * 30 * d, f * show);
    }

    /** Each letter rides the voice on its own. */
    private void letters(Pen p, Geometry g, String s, float dy, float a) {
        if (s.isEmpty() || a <= 0.01f) return;
        float d = g.d, size = 42 * d * textScale, max = g.regionW - 48 * d;
        float tw = p.textWidth(s, size);
        if (tw > max) {
            size *= max / tw;
            tw = max;
        }
        float x = g.blobX - tw / 2;
        for (int i = 0; i < s.length(); i++) {
            float ride = calm ? 0 : sin(clock * 5 - i * 0.75f) * (1.5f + env * 15) * d;
            p.text(s.substring(i, i + 1), x + p.textWidth(s.substring(0, i), size),
                    g.wordY + size * 0.35f + dy + ride, size, alpha(INK, a));
        }
    }

    private void drawChip(Pen p, Geometry g) {
        float d = g.d;
        String s = mode == CONNECT ? "Speaker" : speaker;
        float size = 16 * d * textScale, max = g.chip[2] - g.chip[0] - 64 * d;
        while (s.length() > 2 && p.textWidth(s, size) > max) {
            s = s.substring(0, s.length() - (s.endsWith("\u2026") ? 2 : 1)) + "\u2026";
        }
        float tw = p.textWidth(s, size), cx = (g.chip[0] + g.chip[2]) / 2;
        float full = tw + 58 * d;
        float y = (g.chip[1] + g.chip[3]) / 2 - (1 - enter.x) * (g.chip[3] + 20 * d);
        float beat = 0.5f + 0.5f * sin(clock * (mode == CONNECT ? 5 : 3));
        p.box(cx - full / 2, y - 22 * d, cx + full / 2, y + 22 * d, 22 * d, INK);
        float dx = cx - full / 2 + 23 * d;
        int dot = mode == CONNECT ? 0xFFFFB25E : LIME;
        float halo = (5 + 6 * beat) * d;
        p.box(dx - halo, y - halo, dx + halo, y + halo, halo, alpha(dot, 0.3f));
        p.box(dx - 5 * d, y - 5 * d, dx + 5 * d, y + 5 * d, 5 * d, dot);
        p.text(s, dx + 16 * d, y + size * 0.35f, size, WHITE);
    }

    private void drawPanel(Pen p, Geometry g) {
        float d = g.d, off = (1 - enter.x) * (g.panel[3] - g.panel[1] + 60 * d);
        p.box(g.panel[0], g.panel[1] + off, g.panel[2], g.panel[3] + off,
                Math.min(40 * d, (g.panel[3] - g.panel[1]) / 2), INK);
        for (int i = 0; i < 2; i++) {
            float[] b = i == 0 ? g.micBar : g.echoBar;
            float held = clamp(grab[i].x), cy = (b[1] + b[3]) / 2 + off;
            float hh = Math.min(24 * d, (b[3] - b[1]) / 2 - 3 * d) * (1 + 0.08f * grab[i].x);
            float ix = g.panel[0] + 42 * d;
            p.box(ix - hh, cy - hh, ix + hh, cy + hh, hh * 0.72f, mix(TILE, LIME, held));
            int ink = mix(WHITE, INK, held);
            if (i == 0) micIcon(p, ix, cy, hh / 21, ink);
            else echoIcon(p, ix, cy, hh / 21, ink);

            float l = b[0] + BAR_PAD * d, span = b[2] - b[0] - 2 * BAR_PAD * d;
            float at = clamp(knob[i].x);
            for (int k = 0; k < TICKS; k++) {
                float f = k / (float) (TICKS - 1);
                float near = (float) Math.exp(-Math.pow((f - at) * 11, 2)); // ticks swell around the finger
                float half = (5 + near * (6 + 9 * held)) * d;
                if (i == 0 && f <= at) half += env * 7 * d * (0.5f + 0.5f * sin(clock * 11 + k * 0.9f));
                float x = l + f * span;
                p.line(x, cy - half, x, cy + half, 2.6f * d, f <= at + 0.002f ? LIME : 0xFF5C5C5C);
            }
            float x = l + at * span, half = Math.min(17 + 5 * held, (b[3] - b[1]) / 2 / d - 4) * d;
            float thick = (4 + 3 * held) * d;
            p.box(x - thick, cy - half, x + thick, cy + half, thick, WHITE);
        }
    }

    // Icons are drawn on a 24-unit grid around their centre.
    private static void micIcon(Pen p, float x, float y, float u, int c) {
        float s = 1.7f * u;
        p.arc(x - 6.5f * u, y - 7.5f * u, x + 6.5f * u, y + 5.5f * u, 0, 180, s, c);
        p.line(x, y + 5.5f * u, x, y + 10 * u, s, c);
        p.box(x - 3.4f * u, y - 10.5f * u, x + 3.4f * u, y + 2.5f * u, 3.4f * u, c);
    }

    private static void speakerIcon(Pen p, float x, float y, float u, int c) {
        float s = 1.7f * u;
        p.line(x - 6 * u, y - 10 * u, x + 6 * u, y - 10 * u, s, c);
        p.line(x + 6 * u, y - 10 * u, x + 6 * u, y + 10 * u, s, c);
        p.line(x + 6 * u, y + 10 * u, x - 6 * u, y + 10 * u, s, c);
        p.line(x - 6 * u, y + 10 * u, x - 6 * u, y - 10 * u, s, c);
        p.ring(x, y + 3.5f * u, 3.4f * u, s, c);
        p.box(x - 1.3f * u, y - 6.6f * u, x + 1.3f * u, y - 4 * u, 1.3f * u, c);
    }

    private static void echoIcon(Pen p, float x, float y, float u, int c) {
        float s = 1.7f * u, ox = x - 7 * u;
        p.box(ox - 2 * u, y - 2 * u, ox + 2 * u, y + 2 * u, 2 * u, c);
        for (int i = 1; i <= 3; i++) {
            float r = (1.5f + i * 4) * u;
            p.arc(ox - r, y - r, ox + r, y + r, -42, 84, s, alpha(c, 1.15f - i * 0.27f));
        }
    }

    private static float sin(float v) {
        return (float) Math.sin(v);
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }

    private static int alpha(int c, float a) {
        return (Math.round((c >>> 24) * clamp(a)) << 24) | (c & 0xFFFFFF);
    }

    private static int mix(int a, int b, float f) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) {
            int x = a >>> s & 255, y = b >>> s & 255;
            out |= Math.round(x + (y - x) * f) << s;
        }
        return out;
    }
}
