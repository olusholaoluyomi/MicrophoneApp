import type { Geometry } from './geometry';
import type { Pen } from './pen';

/** Movement and drawing for the whole screen. Matches Scene.java. */
export const CONNECT = 0;
export const READY = 1;
export const LIVE = 2;
export const BAR_PAD = 14;
const INTRO = 1.55;

const INK = 0xff171717;
const TILE = 0xff2a2a2a;
const LIME = 0xffaef880;
const WHITE = 0xffffffff;
const BACKDROP = [0xffe2a862, 0xff9ed462, 0xff80a076];
const BARS = 11;
const HALF = 5;
const TICKS = 31;

class Spring {
  v = 0;
  constructor(
    public x: number,
    readonly k: number,
    readonly c: number,
  ) {}

  to(target: number, dt: number) {
    for (let i = 0; i < 4; i++) {
      this.v += (((target - this.x) * this.k - this.v * this.c) * dt) / 4;
      this.x += (this.v * dt) / 4;
    }
  }
}

export class Scene {
  // Set by the app
  mode = CONNECT;
  level = 0;
  speaker = '';
  mic = 0.25;
  echo = 0.6;
  dragging = -1; // 0 mic level, 1 echo guard
  pressed = false;
  pullX = 0; // finger offset from where it went down
  pullY = 0;
  calm = false; // the phone's reduce-motion setting
  textScale = 1;

  private clock = 0;
  private intro = 0;
  private env = 0;
  private liveFor = 0;
  private scale = new Spring(0, 170, 13);
  private px = new Spring(0, 150, 11);
  private py = new Spring(0, 150, 11);
  private enter = new Spring(0, 90, 13);
  private livePart = new Spring(0, 120, 16);
  private readyPart = new Spring(0, 120, 18);
  private grab = [new Spring(0, 260, 18), new Spring(0, 260, 18)];
  private knob = [new Spring(0.25, 300, 24), new Spring(0.6, 300, 24)];
  private bars = new Float32Array(BARS);
  private barClock = 0;
  private ripple = [9, 9, 9, 9];
  private nextRipple = 0;
  private rippleGap = 0;
  private word = '';
  private oldWord = '';
  private wordAge = 9;
  private heard = 9;
  private hot = 0;
  private message = '';
  private noteLeft = 0;

  inIntro(): boolean {
    return this.intro < INTRO;
  }

  skipIntro(): void {
    this.intro = Math.max(this.intro, INTRO);
  }

  note(s: string): void {
    this.message = s;
    this.noteLeft = s === '' ? 0 : 5;
  }

  /** Sends a wave from the centre, used when the this.mic turns on or off. */
  burst(): void {
    this.ripple[this.nextRipple] = 0;
    this.nextRipple = (this.nextRipple + 1) % this.ripple.length;
    this.scale.v += 2.2;
  }

  step(dt: number): void {
    dt = Math.min(dt, 0.05);
    this.clock += this.calm ? 0 : dt;
    if (this.calm) this.skipIntro();
    this.intro += dt;
    let open = this.intro > INTRO - 0.55;
    this.env += (this.level - this.env) * (this.level > this.env ? 0.45 : 0.09);
    let live = this.mode == LIVE;

    this.scale.to(open ? (this.pressed ? 0.9 : 1) : 0, dt);
    this.enter.to(open ? 1 : 0, dt);
    this.px.to(this.pressed ? soft(this.pullX) : 0, dt);
    this.py.to(this.pressed ? soft(this.pullY) : 0, dt);
    this.livePart.to(live ? 1 : 0, dt);
    this.readyPart.to(this.mode == CONNECT ? 0 : 1, dt);
    for (let i = 0; i < 2; i++) {
      this.grab[i].to(this.dragging == i ? 1 : 0, dt);
      this.knob[i].to(i == 0 ? this.mic : this.echo, dt);
    }

    this.barClock += dt;
    if (this.barClock > 0.055) {
      this.barClock = 0;
      this.bars.copyWithin(0, 1);
      this.bars[BARS - 1] = live ? this.env : 0;
    }
    for (let i = 0; i < this.ripple.length; i++) this.ripple[i] += dt / 1.3;
    this.rippleGap += dt;
    if (live && !this.calm && this.env > 0.25 && this.rippleGap > 0.42) {
      this.rippleGap = 0;
      this.ripple[this.nextRipple] = 0;
      this.nextRipple = (this.nextRipple + 1) % this.ripple.length;
    }

    this.liveFor = live ? this.liveFor + dt : 0;
    this.heard = this.env > 0.07 ? 0 : this.heard + dt;
    this.hot = live && this.level > 0.93 ? Math.min(1, this.hot + dt * 3) : Math.max(0, this.hot - dt);
    this.wordAge += dt;
    this.noteLeft -= dt;
    this.pickWord();
  }

  private pickWord(): void {
    if (this.dragging >= 0) {
      this.word =
        this.dragging == 0
          ? 'Mic ' + Math.round(this.mic * 400)
          : this.echo < 0.005
            ? 'Echo guard off'
            : 'Echo guard ' + Math.round(this.echo * 100);
      this.oldWord = ''; // follows the finger directly, no transition
      this.wordAge = 1;
      return;
    }
    let s: string;
    let voice = false;
    if (this.mode == CONNECT) s = 'Connect';
    else if (this.mode == READY) s = 'Tap';
    else if (this.liveFor < 1.4) s = 'Live';
    else {
      voice = true;
      s = this.hot > 0.6 ? 'Softer' : this.heard < 1.6 ? 'Lovely' : 'Speak';
    }
    if (s !== this.word && (!voice || this.wordAge > 1.3)) {
      this.oldWord = this.word;
      this.word = s;
      this.wordAge = 0;
    }
  }

  draw(p: Pen, g: Geometry): void {
    if (this.inIntro()) this.drawIntro(p, g);
    else this.drawStage(p, g);
  }

  private drawIntro(p: Pen, g: Geometry): void {
    let d = g.d,
      r0 = 13 * d;
    p.gradient(g.w, g.h, [INK, INK]);
    let t = this.intro;
    let reveal = clamp((t - 1.0) / (INTRO - 1.0));
    if (t < 0.42) {
      // A drop of light falls and stretches
      let f = t / 0.42;
      let y = -r0 + (g.blobY + r0) * f * f;
      let s = 1 + 0.9 * f,
        half = r0 / Math.sqrt(s);
      p.box(g.blobX - half, y - r0 * s, g.blobX + half, y + r0 * s, half, LIME);
    } else {
      // It lands and splashes into dancing sound pills
      let f = clamp((t - 0.42) / 0.3);
      let spread = 1 - (1 - f) * (1 - f) * (1 - f);
      let ring = clamp((t - 0.42) / 0.55);
      p.ring(
        g.blobX,
        g.blobY,
        r0 + ring * g.blobR * 1.5,
        3 * d * (1 - ring) + 0.1,
        alpha(LIME, 0.7 * (1 - ring)),
      );
      for (let i = -3; i <= 3; i++) {
        let x = g.blobX + i * 24 * d * spread,
          half = r0 * 0.62;
        let dance = Math.abs(Math.sin((t - 0.42) * 9 - Math.abs(i) * 0.75));
        let tall = half + spread * dance * (64 - Math.abs(i) * 13) * d;
        p.box(x - half, g.blobY - tall, x + half, g.blobY + tall, half, LIME);
      }
    }
    if (reveal > 0) {
      // The colour world opens from the same point
      let far = Math.hypot(g.w, g.h);
      let e = reveal * reveal * (3 - 2 * reveal);
      p.clipCircle(g.blobX, g.blobY, e * far);
      this.drawStage(p, g);
      p.unclip();
      p.ring(g.blobX, g.blobY, e * far, 10 * d * (1 - reveal) + 0.1, LIME);
    }
  }

  private drawStage(p: Pen, g: Geometry): void {
    let d = g.d;
    let big = Math.max(g.w, g.h);
    let liveMix = clamp(this.livePart.x),
      readyMix = clamp(this.readyPart.x);

    // Slow light that brightens with the voice
    p.gradient(g.w, g.h, BACKDROP);
    let t = this.clock * 0.45;
    let swell = 1 + this.env * 0.35;
    p.glow(
      g.w * (0.2 + 0.18 * sin(t)),
      g.h * (0.18 + 0.1 * sin(t * 1.3 + 1)),
      big * 0.42 * swell,
      alpha(0xffffb25e, 0.75),
    );
    p.glow(
      g.w * (0.85 + 0.15 * sin(t * 0.8 + 2)),
      g.h * (0.35 + 0.14 * sin(t * 1.1)),
      big * 0.45 * swell,
      alpha(0xffa6f060, 0.8),
    );
    p.glow(
      g.w * (0.35 + 0.25 * sin(t * 0.7 + 4)),
      g.h * (0.75 + 0.1 * sin(t + 3)),
      big * 0.4 * swell,
      alpha(0xff5f8f70, 0.6),
    );

    let cx = g.blobX + this.px.x * d,
      cy = g.blobY + this.py.x * d;
    let r = g.blobR * Math.max(0, this.scale.x) * (1 + this.env * 0.1);

    for (const age of this.ripple) {
      if (age < 1)
        p.ring(cx, cy, r * (1 + age * 1.1), (1 - age) * 7 * d + 0.1, alpha(WHITE, 0.55 * (1 - age)));
    }
    // Soft halo, then the body
    p.shape(this.blob(cx, cy, r * (1.13 + this.env * 0.12), 1.6, 1.7), alpha(WHITE, 0.22));
    p.shape(this.blob(cx, cy, r, 1, 0), mix(mix(0xff3a3f3a, WHITE, readyMix), INK, liveMix));

    // What is inside the blob
    if (liveMix > 0.02) {
      let step = (r * 1.15) / BARS,
        half = step * 0.3;
      for (let i = 0; i < BARS; i++) {
        let shade = 1 - Math.abs(i - HALF) / BARS;
        let tall = half + Math.sqrt(this.bars[i]) * r * 0.42 * shade * liveMix;
        let x = cx + (i - HALF) * step,
          y = cy - r * 0.1;
        p.box(x - half, y - tall, x + half, y + tall, half, alpha(LIME, liveMix));
      }
      let s = r * 0.085,
        y = cy + r * 0.6;
      p.box(cx - s, y - s, cx + s, y + s, s * 0.35, alpha(WHITE, liveMix));
    }
    let rest = 1 - liveMix,
      u = r / 30;
    if (rest > 0.02) {
      micIcon(p, cx, cy, u, alpha(INK, rest * readyMix));
      speakerIcon(p, cx, cy, u, alpha(WHITE, rest * (1 - readyMix)));
    }

    this.drawWord(p, g);
    this.drawChip(p, g);
    this.drawPanel(p, g);
  }

  private blob(cx: number, cy: number, r: number, wild: number, phase: number): Float32Array {
    let n = 120;
    let xy = new Float32Array(n * 2);
    let a = (this.calm ? 0 : 0.028 + this.env * 0.1) * wild;
    let dx = this.px.v * 0.0011,
      dy = this.py.v * 0.0011; // smears in the direction it moves
    for (let i = 0; i < n; i++) {
      let q = (2 * Math.PI * i) / n;
      let k =
        1 +
        a *
          (Math.sin(3 * q + this.clock * 1.7 + phase) +
            0.7 * Math.sin(2 * q - this.clock * 1.2 + phase) +
            0.45 * Math.sin(5 * q + this.clock * 2.6));
      let c = Math.cos(q),
        s = Math.sin(q);
      let along = c * dx + s * dy;
      k += Math.max(-0.25, Math.min(0.25, along * (along > 0 ? 0.6 : 1)));
      xy[i * 2] = cx + c * r * k;
      xy[i * 2 + 1] = cy + s * r * k;
    }
    return xy;
  }

  private drawWord(p: Pen, g: Geometry): void {
    let d = g.d,
      show = clamp(this.enter.x);
    if (this.noteLeft > 0) {
      let a = clamp(Math.min(this.noteLeft * 3, (5 - this.noteLeft) * 6)) * show;
      let size = 16 * d * this.textScale,
        max = g.regionW - 72 * d;
      let tw = p.textWidth(this.message, size);
      if (tw > max) {
        size *= max / tw;
        tw = max;
      }
      let hh = 22 * d;
      p.box(
        g.blobX - tw / 2 - 20 * d,
        g.wordY - hh,
        g.blobX + tw / 2 + 20 * d,
        g.wordY + hh,
        hh,
        alpha(INK, a),
      );
      p.text(this.message, g.blobX - tw / 2, g.wordY + size * 0.35, size, alpha(WHITE, a));
      return;
    }
    let f = clamp(this.wordAge / 0.35);
    if (f < 1) this.letters(p, g, this.oldWord, -f * 26 * d, (1 - f) * (1 - f) * show);
    this.letters(p, g, this.word, (1 - f) * (1 - f) * 30 * d, f * show);
  }

  /** Each letter rides the voice on its own. */
  private letters(p: Pen, g: Geometry, s: string, dy: number, a: number): void {
    if (s === '' || a <= 0.01) return;
    let d = g.d,
      size = 42 * d * this.textScale,
      max = g.regionW - 48 * d;
    let tw = p.textWidth(s, size);
    if (tw > max) {
      size *= max / tw;
      tw = max;
    }
    let x = g.blobX - tw / 2;
    for (let i = 0; i < s.length; i++) {
      let ride = this.calm ? 0 : sin(this.clock * 5 - i * 0.75) * (1.5 + this.env * 15) * d;
      p.text(
        s.substring(i, i + 1),
        x + p.textWidth(s.substring(0, i), size),
        g.wordY + size * 0.35 + dy + ride,
        size,
        alpha(INK, a),
      );
    }
  }

  private drawChip(p: Pen, g: Geometry): void {
    let d = g.d;
    let s = this.mode == CONNECT ? 'Speaker' : this.speaker;
    let size = 16 * d * this.textScale,
      max = g.chip[2] - g.chip[0] - 64 * d;
    while (s.length > 2 && p.textWidth(s, size) > max) {
      s = s.substring(0, s.length - (s.endsWith('\u2026') ? 2 : 1)) + '\u2026';
    }
    let tw = p.textWidth(s, size),
      cx = (g.chip[0] + g.chip[2]) / 2;
    let full = tw + 58 * d;
    let y = (g.chip[1] + g.chip[3]) / 2 - (1 - this.enter.x) * (g.chip[3] + 20 * d);
    let beat = 0.5 + 0.5 * sin(this.clock * (this.mode == CONNECT ? 5 : 3));
    p.box(cx - full / 2, y - 22 * d, cx + full / 2, y + 22 * d, 22 * d, INK);
    let dx = cx - full / 2 + 23 * d;
    let dot = this.mode == CONNECT ? 0xffffb25e : LIME;
    let halo = (5 + 6 * beat) * d;
    p.box(dx - halo, y - halo, dx + halo, y + halo, halo, alpha(dot, 0.3));
    p.box(dx - 5 * d, y - 5 * d, dx + 5 * d, y + 5 * d, 5 * d, dot);
    p.text(s, dx + 16 * d, y + size * 0.35, size, WHITE);
  }

  private drawPanel(p: Pen, g: Geometry): void {
    let d = g.d,
      off = (1 - this.enter.x) * (g.panel[3] - g.panel[1] + 60 * d);
    p.box(
      g.panel[0],
      g.panel[1] + off,
      g.panel[2],
      g.panel[3] + off,
      Math.min(40 * d, (g.panel[3] - g.panel[1]) / 2),
      INK,
    );
    for (let i = 0; i < 2; i++) {
      let b = i == 0 ? g.micBar : g.echoBar;
      let held = clamp(this.grab[i].x),
        cy = (b[1] + b[3]) / 2 + off;
      let hh = Math.min(24 * d, (b[3] - b[1]) / 2 - 3 * d) * (1 + 0.08 * this.grab[i].x);
      let ix = g.panel[0] + 42 * d;
      p.box(ix - hh, cy - hh, ix + hh, cy + hh, hh * 0.72, mix(TILE, LIME, held));
      let ink = mix(WHITE, INK, held);
      if (i == 0) micIcon(p, ix, cy, hh / 21, ink);
      else echoIcon(p, ix, cy, hh / 21, ink);

      let l = b[0] + BAR_PAD * d,
        span = b[2] - b[0] - 2 * BAR_PAD * d;
      let at = clamp(this.knob[i].x);
      for (let k = 0; k < TICKS; k++) {
        let f = k / (TICKS - 1);
        let near = Math.exp(-Math.pow((f - at) * 11, 2)); // ticks swell around the finger
        let half = (5 + near * (6 + 9 * held)) * d;
        if (i == 0 && f <= at) half += this.env * 7 * d * (0.5 + 0.5 * sin(this.clock * 11 + k * 0.9));
        let x = l + f * span;
        p.line(x, cy - half, x, cy + half, 2.6 * d, f <= at + 0.002 ? LIME : 0xff5c5c5c);
      }
      let x = l + at * span,
        half = Math.min(17 + 5 * held, (b[3] - b[1]) / 2 / d - 4) * d;
      let thick = (4 + 3 * held) * d;
      p.box(x - thick, cy - half, x + thick, cy + half, thick, WHITE);
    }
  }
}

function soft(v: number): number {
  return Math.tanh(v / 260) * 90;
}

// Icons are drawn on a 24-unit grid around their centre.
function micIcon(p: Pen, x: number, y: number, u: number, c: number): void {
  let s = 1.7 * u;
  p.arc(x - 6.5 * u, y - 7.5 * u, x + 6.5 * u, y + 5.5 * u, 0, 180, s, c);
  p.line(x, y + 5.5 * u, x, y + 10 * u, s, c);
  p.box(x - 3.4 * u, y - 10.5 * u, x + 3.4 * u, y + 2.5 * u, 3.4 * u, c);
}

function speakerIcon(p: Pen, x: number, y: number, u: number, c: number): void {
  let s = 1.7 * u;
  p.line(x - 6 * u, y - 10 * u, x + 6 * u, y - 10 * u, s, c);
  p.line(x + 6 * u, y - 10 * u, x + 6 * u, y + 10 * u, s, c);
  p.line(x + 6 * u, y + 10 * u, x - 6 * u, y + 10 * u, s, c);
  p.line(x - 6 * u, y + 10 * u, x - 6 * u, y - 10 * u, s, c);
  p.ring(x, y + 3.5 * u, 3.4 * u, s, c);
  p.box(x - 1.3 * u, y - 6.6 * u, x + 1.3 * u, y - 4 * u, 1.3 * u, c);
}

function echoIcon(p: Pen, x: number, y: number, u: number, c: number): void {
  let s = 1.7 * u,
    ox = x - 7 * u;
  p.box(ox - 2 * u, y - 2 * u, ox + 2 * u, y + 2 * u, 2 * u, c);
  for (let i = 1; i <= 3; i++) {
    let r = (1.5 + i * 4) * u;
    p.arc(ox - r, y - r, ox + r, y + r, -42, 84, s, alpha(c, 1.15 - i * 0.27));
  }
}

function sin(v: number): number {
  return Math.sin(v);
}

function clamp(v: number): number {
  return Math.max(0, Math.min(1, v));
}

function alpha(c: number, a: number): number {
  return (Math.round((c >>> 24) * clamp(a)) << 24) | (c & 0xffffff);
}

function mix(a: number, b: number, f: number): number {
  let out = 0;
  for (let s = 0; s < 32; s += 8) {
    let x = (a >>> s) & 255,
      y = (b >>> s) & 255;
    out |= Math.round(x + (y - x) * f) << s;
  }
  return out;
}
