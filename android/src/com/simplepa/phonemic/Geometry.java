package com.simplepa.phonemic;

/** Works out where everything goes for any screen shape. All values are pixels. */
final class Geometry {
    final float w, h, d;
    final float[] chip, panel, micBar, echoBar;
    final float blobX, blobY, blobR, wordY, regionW;

    Geometry(float w, float h, float il, float it, float ir, float ib, float d) {
        this.w = w;
        this.h = h;
        this.d = d;
        float aw = w - il - ir, ah = h - it - ib;
        boolean wide = aw > ah * 1.15f;
        float ph = Math.min(176 * d, ah * (wide ? 0.8f : 0.36f));
        float left, right, bottom;
        if (wide) {
            float pw = Math.min(aw * 0.46f, 440 * d);
            float pr = w - ir - 12 * d, pt = it + (ah - ph) / 2;
            panel = new float[]{pr - pw, pt, pr, pt + ph};
            left = il;
            right = panel[0];
            bottom = h - ib - 10 * d;
        } else {
            float pw = Math.min(aw - 16 * d, 520 * d);
            float pl = il + (aw - pw) / 2, pb = h - ib - 8 * d;
            panel = new float[]{pl, pb - ph, pl + pw, pb};
            left = il;
            right = w - ir;
            bottom = panel[1] - 10 * d;
        }
        float cx = (left + right) / 2;
        float cw = Math.min(right - left - 32 * d, 300 * d);
        float top = it + 10 * d;
        chip = new float[]{cx - cw / 2, top, cx + cw / 2, top + 48 * d};
        top = chip[3];
        regionW = right - left;
        float word = Math.min(76 * d, (bottom - top) * 0.28f);
        float room = bottom - top - word;
        blobX = cx;
        blobR = Math.max(36 * d, Math.min(150 * d, Math.min(regionW * 0.31f, room * 0.37f)));
        blobY = top + room / 2;
        wordY = bottom - word / 2;

        float pad = 12 * d, rh = (ph - 2 * pad) / 2;
        float bl = panel[0] + 72 * d, br = panel[2] - 12 * d;
        micBar = new float[]{bl, panel[1] + pad, br, panel[1] + pad + rh};
        echoBar = new float[]{bl, panel[1] + pad + rh, br, panel[1] + pad + 2 * rh};
    }
}
