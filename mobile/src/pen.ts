import {
  ClipOp,
  PaintStyle,
  StrokeCap,
  TileMode,
  type SkCanvas,
  type SkFont,
} from '@shopify/react-native-skia';
import type { Skia as SkiaValue } from '@shopify/react-native-skia';

type SkiaApi = typeof SkiaValue;

/** The few drawing calls the scene needs. Colours are 0xAARRGGBB. */
export interface Pen {
  gradient(w: number, h: number, colors: number[]): void;
  glow(x: number, y: number, r: number, color: number): void;
  shape(xy: Float32Array, color: number): void;
  box(l: number, t: number, r: number, b: number, radius: number, color: number): void;
  ring(x: number, y: number, r: number, width: number, color: number): void;
  line(x1: number, y1: number, x2: number, y2: number, width: number, color: number): void;
  arc(
    l: number,
    t: number,
    r: number,
    b: number,
    start: number,
    sweep: number,
    width: number,
    color: number,
  ): void;
  text(s: string, x: number, baseline: number, size: number, color: number): void;
  textWidth(s: string, size: number): number;
  clipCircle(x: number, y: number, r: number): void;
  unclip(): void;
}

const rgba = (c: number) =>
  Float32Array.of(((c >>> 16) & 255) / 255, ((c >>> 8) & 255) / 255, (c & 255) / 255, (c >>> 24) / 255);

export function createPen(Skia: SkiaApi, font: SkFont) {
  let c: SkCanvas;
  const fill = Skia.Paint();
  const stroke = Skia.Paint();
  const shade = Skia.Paint();
  for (const p of [fill, stroke, shade]) p.setAntiAlias(true);
  stroke.setStyle(PaintStyle.Stroke);
  stroke.setStrokeCap(StrokeCap.Round);

  const line = (width: number, color: number) => {
    stroke.setStrokeWidth(width);
    stroke.setColor(rgba(color));
    return stroke;
  };
  const solid = (color: number) => {
    fill.setColor(rgba(color));
    return fill;
  };

  const pen: Pen = {
    gradient(w, h, colors) {
      shade.setShader(
        Skia.Shader.MakeLinearGradient(
          { x: 0, y: 0 },
          { x: w, y: h },
          colors.map(rgba),
          null,
          TileMode.Clamp,
        ),
      );
      c.drawRect(Skia.XYWHRect(0, 0, w, h), shade);
    },
    glow(x, y, r, color) {
      shade.setShader(
        Skia.Shader.MakeRadialGradient(
          { x, y },
          r,
          [rgba(color), rgba(color & 0xffffff)],
          null,
          TileMode.Clamp,
        ),
      );
      c.drawCircle(x, y, r, shade);
    },
    shape(xy, color) {
      const path = Skia.PathBuilder.Make();
      path.moveTo(xy[0], xy[1]);
      for (let i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
      c.drawPath(path.close().detach(), solid(color));
    },
    box(l, t, r, b, radius, color) {
      c.drawRRect(Skia.RRectXY(Skia.XYWHRect(l, t, r - l, b - t), radius, radius), solid(color));
    },
    ring(x, y, r, width, color) {
      c.drawCircle(x, y, r, line(width, color));
    },
    line(x1, y1, x2, y2, width, color) {
      c.drawLine(x1, y1, x2, y2, line(width, color));
    },
    arc(l, t, r, b, start, sweep, width, color) {
      c.drawArc(Skia.XYWHRect(l, t, r - l, b - t), start, sweep, false, line(width, color));
    },
    text(s, x, baseline, size, color) {
      font.setSize(size);
      c.drawText(s, x, baseline, solid(color), font);
    },
    textWidth(s, size) {
      font.setSize(size);
      return font.getTextWidth(s);
    },
    clipCircle(x, y, r) {
      c.save();
      const edge = Math.max(r, 0.1);
      c.clipRRect(
        Skia.RRectXY(Skia.XYWHRect(x - edge, y - edge, edge * 2, edge * 2), edge, edge),
        ClipOp.Intersect,
        true,
      );
    },
    unclip() {
      c.restore();
    },
  };
  return {
    pen,
    on(canvas: SkCanvas) {
      c = canvas;
      return pen;
    },
  };
}
