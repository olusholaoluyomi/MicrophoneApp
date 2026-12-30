package com.simplepa.phonemic;

/** The few drawing calls the scene needs, so it can be rendered on a phone or in a test. */
interface Pen {
    void gradient(float w, float h, int[] colors);
    void glow(float x, float y, float r, int color);
    void shape(float[] xy, int color);
    void box(float l, float t, float r, float b, float radius, int color);
    void ring(float x, float y, float r, float width, int color);
    void line(float x1, float y1, float x2, float y2, float width, int color);
    void arc(float l, float t, float r, float b, float start, float sweep, float width, int color);
    void text(String s, float x, float baseline, float size, int color);
    float textWidth(String s, float size);
    void clipCircle(float x, float y, float r);
    void unclip();
}
