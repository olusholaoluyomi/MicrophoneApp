/** Works out where everything goes for any screen shape. Matches Geometry.java. */
export type Box = [number, number, number, number];

export class Geometry {
  readonly w: number;
  readonly h: number;
  readonly d: number;
  readonly chip: Box;
  readonly panel: Box;
  readonly micBar: Box;
  readonly echoBar: Box;
  readonly blobX: number;
  readonly blobY: number;
  readonly blobR: number;
  readonly wordY: number;
  readonly regionW: number;

  /** Insets are left, top, right, bottom. d is pixels per unit: 1 in React Native. */
  constructor(w: number, h: number, il: number, it: number, ir: number, ib: number, d = 1) {
    this.w = w;
    this.h = h;
    this.d = d;
    const aw = w - il - ir,
      ah = h - it - ib;
    const wide = aw > ah * 1.15;
    const ph = Math.min(176 * d, ah * (wide ? 0.8 : 0.36));
    let left: number, right: number, bottom: number;
    if (wide) {
      const pw = Math.min(aw * 0.46, 440 * d);
      const pr = w - ir - 12 * d,
        pt = it + (ah - ph) / 2;
      this.panel = [pr - pw, pt, pr, pt + ph];
      left = il;
      right = this.panel[0];
      bottom = h - ib - 10 * d;
    } else {
      const pw = Math.min(aw - 16 * d, 520 * d);
      const pl = il + (aw - pw) / 2,
        pb = h - ib - 8 * d;
      this.panel = [pl, pb - ph, pl + pw, pb];
      left = il;
      right = w - ir;
      bottom = this.panel[1] - 10 * d;
    }
    const cx = (left + right) / 2;
    const cw = Math.min(right - left - 32 * d, 300 * d);
    let top = it + 10 * d;
    this.chip = [cx - cw / 2, top, cx + cw / 2, top + 48 * d];
    top = this.chip[3];
    this.regionW = right - left;
    const word = Math.min(76 * d, (bottom - top) * 0.28);
    const room = bottom - top - word;
    this.blobX = cx;
    this.blobR = Math.max(36 * d, Math.min(150 * d, Math.min(this.regionW * 0.31, room * 0.37)));
    this.blobY = top + room / 2;
    this.wordY = bottom - word / 2;

    const pad = 12 * d,
      rh = (ph - 2 * pad) / 2;
    const bl = this.panel[0] + 72 * d,
      br = this.panel[2] - 12 * d;
    this.micBar = [bl, this.panel[1] + pad, br, this.panel[1] + pad + rh];
    this.echoBar = [bl, this.panel[1] + pad + rh, br, this.panel[1] + pad + 2 * rh];
  }
}
