package com.simplepa.phonemic;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;

/** Renders the app's real scene code to pictures. */
public class Preview implements Pen {
    final Graphics2D g; Shape old;
    Preview(Graphics2D g) { this.g = g;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON); }
    static Color c(int v) { return new Color(v, true); }
    Font f(float s) { return new Font("SansSerif", Font.PLAIN, 10).deriveFont(s); }
    void st(float w, int col) { g.setColor(c(col)); g.setStroke(new BasicStroke(w, 1, 1)); }
    public void gradient(float w, float h, int[] k) {
        Color[] cs = new Color[k.length]; float[] at = new float[k.length];
        for (int i = 0; i < k.length; i++) { cs[i] = c(k[i]); at[i] = i / (k.length - 1f); }
        g.setPaint(new LinearGradientPaint(0, 0, w, h, at, cs)); g.fill(new Rectangle2D.Float(0, 0, w, h)); }
    public void glow(float x, float y, float r, int k) {
        g.setPaint(new RadialGradientPaint(x, y, r, new float[]{0, 1}, new Color[]{c(k), c(k & 0xFFFFFF)}));
        g.fill(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }
    public void shape(float[] p, int k) { Path2D q = new Path2D.Float(); q.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) q.lineTo(p[i], p[i + 1]); q.closePath(); g.setColor(c(k)); g.fill(q); }
    public void box(float l, float t, float r, float b, float q, int k) { g.setColor(c(k));
        g.fill(new RoundRectangle2D.Float(l, t, r - l, b - t, 2 * q, 2 * q)); }
    public void ring(float x, float y, float r, float w, int k) { st(w, k); g.draw(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }
    public void line(float a, float b, float x, float y, float w, int k) { st(w, k); g.draw(new Line2D.Float(a, b, x, y)); }
    public void arc(float l, float t, float r, float b, float s, float e, float w, int k) { st(w, k);
        g.draw(new Arc2D.Float(l, t, r - l, b - t, -s, -e, Arc2D.OPEN)); }
    public void text(String s, float x, float y, float z, int k) { g.setColor(c(k)); g.setFont(f(z)); g.drawString(s, x, y); }
    public float textWidth(String s, float z) { return (float) f(z).getStringBounds(s, g.getFontRenderContext()).getWidth(); }
    public void clipCircle(float x, float y, float r) { old = g.getClip(); g.clip(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r)); }
    public void unclip() { g.setClip(old); }

    static void run(Scene s, float secs) { for (float t = 0; t < secs; t += 1 / 60f) {
        s.level = s.mode == Scene.LIVE ? (float) (0.55 * Math.abs(Math.sin(t * 5)) + 0.12) : 0; s.step(1 / 60f); } }
    static BufferedImage shot(Scene s, int w, int h, float d, int top, int bot) {
        BufferedImage im = new BufferedImage(w, h, 2); Graphics2D g = im.createGraphics();
        s.draw(new Preview(g), new Geometry(w, h, 0, top, 0, bot, d)); return im; }
    static Scene scene(int mode) { Scene s = new Scene(); s.mode = mode; s.speaker = "LG XBOOM"; return s; }
    static void sheet(String name, int cellH, BufferedImage... a) throws Exception {
        int x = 10; for (BufferedImage i : a) x += i.getWidth() * cellH / i.getHeight() + 10;
        BufferedImage o = new BufferedImage(x, cellH + 20, 1); Graphics2D g = o.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(Color.GRAY); g.fillRect(0, 0, x, cellH + 20); x = 10;
        for (BufferedImage i : a) { int w = i.getWidth() * cellH / i.getHeight(); g.drawImage(i, x, 10, w, cellH, null); x += w + 10; }
        javax.imageio.ImageIO.write(o, "png", new File("out/" + name)); }

    public static void main(String[] z) throws Exception {
        float[] at = {0.3f, 0.55f, 0.85f, 1.2f, 1.4f};
        BufferedImage[] in = new BufferedImage[5];
        for (int i = 0; i < 5; i++) { Scene s = scene(1); run(s, at[i]); in[i] = shot(s, 1080, 2340, 2.75f, 90, 60); }
        sheet("intro.png", 760, in);
        Scene a = scene(0); run(a, 4);
        Scene b = scene(1); run(b, 4);
        Scene c = scene(1); run(c, 3); c.mode = 2; c.burst(); run(c, 4);
        Scene e = scene(1); run(e, 3); e.dragging = 1; e.echo = 0.8f; run(e, 0.6f);
        Scene n = scene(0); run(n, 3); n.note("Speaker disconnected"); run(n, 1);
        sheet("states.png", 900, shot(a, 1080, 2340, 2.75f, 90, 60), shot(b, 1080, 2340, 2.75f, 90, 60),
                shot(c, 1080, 2340, 2.75f, 90, 60), shot(e, 1080, 2340, 2.75f, 90, 60), shot(n, 1080, 2340, 2.75f, 90, 60));
        sheet("sizes.png", 520, shot(c, 2340, 1080, 2.75f, 60, 0), shot(c, 720, 1280, 2f, 48, 96),
                shot(c, 1080, 1100, 2.75f, 0, 60), shot(c, 1600, 2560, 2f, 48, 0));
    }
}
