// cc -O2 -fsanitize=address,undefined test/mic_core_test.c ios/MicCore.c -lm && ./a.out speech.wav
#include "../ios/MicCore.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>

static int bad = 0;
static void check(const char *n, int ok, double v) { printf("%s %s %.4f\n", ok ? "PASS" : "FAIL", n, v); bad |= !ok; }

static double tone(double hz, double amp, float gain) {
    mic_core *m = mic_core_create(48000);
    mic_core_set(m, gain, 0);
    float in[256], out[256]; double peak = 0;
    for (int b = 0; b < 400; b++) {
        for (int i = 0; i < 256; i++) in[i] = (float)(amp * sin(2 * M_PI * hz * (b * 256 + i) / 48000));
        mic_core_push(m, in, 256); mic_core_pull(m, out, 256);
        if (b > 200) for (int i = 0; i < 256; i++) peak = fmax(peak, fabs(out[i]));
    }
    mic_core_destroy(m); return peak;
}

int main(int c, char **v) {
    check("speech passes", fabs(tone(1000, 0.3, 1) - 0.3) < 0.01, tone(1000, 0.3, 1));
    check("rumble is cut", tone(40, 0.3, 1) < 0.05, tone(40, 0.3, 1));
    check("loud is limited", tone(1000, 1, 4) <= 1 && tone(1000, 1, 4) > 0.9, tone(1000, 1, 4));

    FILE *f = fopen(v[c - 1], "rb"); fseek(f, 0, SEEK_END); long n = (ftell(f) - 44) / 2; fseek(f, 44, SEEK_SET);
    short *s = malloc((size_t)n * 2); n = (long)fread(s, 2, (size_t)n, f); fclose(f);
    // Same speech with the guard off and on: the difference is what the guard took away
    float guards[] = {0.3f, 0.6f};
    for (int g = 0; g < 2; g++) {
        mic_core *a = mic_core_create(22050), *b = mic_core_create(22050);
        mic_core_set(a, 1, 0); mic_core_set(b, 1, guards[g]);
        double ea = 0, eb = 0; float in[200], oa[200], ob[200];
        for (long i = 0; i + 200 <= n; i += 200) {
            for (int k = 0; k < 200; k++) in[k] = s[i + k] / 32768.0f;
            mic_core_push(a, in, 200); mic_core_push(b, in, 200);
            mic_core_pull(a, oa, 200); mic_core_pull(b, ob, 200);
            for (int k = 0; k < 200; k++) { ea += oa[k] * oa[k]; eb += ob[k] * ob[k]; }
        }
        check(g ? "speech kept, guard 60%" : "speech kept, guard 30%", eb / ea > 0.98, eb / ea);
        check("no gaps when steady", mic_core_gaps(b) == 0, mic_core_gaps(b));
        mic_core_destroy(a); mic_core_destroy(b);
    }
    // Uneven delivery: pushes arrive late in clumps, buffer must grow until gaps stop
    mic_core *m = mic_core_create(48000); float x[4800] = {0}, o[480]; int at = 0;
    for (int i = 0; i < 4800; i++) x[i] = 0.3f * (float)sin(i * 0.1);
    for (int t = 0; t < 3000; t++) {
        if (t % 8 == 7) mic_core_push(m, x, 3840);
        mic_core_pull(m, o, 480);
        if (t == 1500) at = mic_core_gaps(m);
    }
    check("buffer adapts, late gaps", mic_core_gaps(m) == at, mic_core_gaps(m) - at);
    printf("settled at %d ms after %d gaps\n", mic_core_buffer_ms(m), at);
    mic_core_destroy(m); free(s);
    return bad;
}
