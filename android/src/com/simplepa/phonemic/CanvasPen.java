package com.simplepa.phonemic;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

final class CanvasPen implements Pen {
    Canvas c;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint type = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    CanvasPen() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        type.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    @Override
    public void gradient(float w, float h, int[] colors) {
        shade.setShader(new LinearGradient(0, 0, w, h, colors, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, shade);
    }

    @Override
    public void glow(float x, float y, float r, int color) {
        shade.setShader(new RadialGradient(x, y, r, color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, shade);
    }

    @Override
    public void shape(float[] xy, int color) {
        path.rewind();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        path.close();
        fill.setColor(color);
        c.drawPath(path, fill);
    }

    @Override
    public void box(float l, float t, float r, float b, float radius, int color) {
        fill.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, fill);
    }

    @Override
    public void ring(float x, float y, float r, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawCircle(x, y, r, stroke);
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawLine(x1, y1, x2, y2, stroke);
    }

    @Override
    public void arc(float l, float t, float r, float b, float start, float sweep, float width, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        rect.set(l, t, r, b);
        c.drawArc(rect, start, sweep, false, stroke);
    }

    @Override
    public void text(String s, float x, float baseline, float size, int color) {
        type.setTextSize(size);
        type.setColor(color);
        c.drawText(s, x, baseline, type);
    }

    @Override
    public float textWidth(String s, float size) {
        type.setTextSize(size);
        return type.measureText(s);
    }

    @Override
    public void clipCircle(float x, float y, float r) {
        c.save();
        path.rewind();
        path.addCircle(x, y, Math.max(r, 0.1f), Path.Direction.CW);
        c.clipPath(path);
    }

    @Override
    public void unclip() {
        c.restore();
    }
}
