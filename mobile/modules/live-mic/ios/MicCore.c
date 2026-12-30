#include "MicCore.h"

#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

// Same behaviour as EchoRemover.java, HowlBreaker.java and VoiceFilter.java, where the ideas are
// explained. Keep them in step.
#define BANDS 24
#define PAST 100
#define MIN_LAG 4
#define MAX_LAG 90
#define TAIL 0.80f
#define LOOK 150
#define REST 90
#define LOUD 0.12f
#define KNEE 0.7f
#define RING 65536 // power of two, over a second of sound

typedef struct {
    int block, size, bins, now, lag;
    long frames;
    float trust, cap;
    float *window, *cosv, *sinv, *mic_prev, *sent_prev, *overlap, *re, *im;
    float *smear, *power, *gain, *sent_power; // sent_power holds PAST rows of bins
    int *band_of;
    int edge[BANDS + 1];
    float sent_shape[PAST][BANDS], sent_mean[BANDS], mic_mean[BANDS], match[PAST], back[BANDS];
} remover;

typedef struct {
    float levels[LOOK], most, gain;
    int pos, seen, rest;
} breaker;

struct mic_core {
    int rate, block;
    _Atomic float gain, guard, level;
    _Atomic int gaps, prime, echo_ms;

    // Used only by push
    float *acc;
    int have;
    double b0, b1, b2, a1, a2, x1, x2, y1, y2;
    remover echo;
    breaker howl;

    // Shared
    float ring[RING];
    _Atomic unsigned head, tail; // head: next write, tail: next read

    // Used only by pull
    int primed;
    float loud;
};

static int remover_init(remover *e, int rate) {
    e->block = rate / 100;
    int n = 1;
    while (n < 2 * e->block) n <<= 1;
    e->size = n;
    e->bins = n / 2 + 1;
    e->lag = -1;
    e->cap = 16;
    size_t b = (size_t)e->block, z = (size_t)n, k = (size_t)e->bins, f = sizeof(float);
    e->window = calloc(2 * b, f);
    e->cosv = calloc(z / 2, f);
    e->sinv = calloc(z / 2, f);
    e->mic_prev = calloc(b, f);
    e->sent_prev = calloc(b, f);
    e->overlap = calloc(b, f);
    e->re = calloc(z, f);
    e->im = calloc(z, f);
    e->smear = calloc(k, f);
    e->power = calloc(k, f);
    e->gain = calloc(k, f);
    e->sent_power = calloc(PAST * k, f);
    e->band_of = calloc(k, sizeof(int));
    if (!e->window || !e->cosv || !e->sinv || !e->mic_prev || !e->sent_prev || !e->overlap || !e->re ||
        !e->im || !e->smear || !e->power || !e->gain || !e->sent_power || !e->band_of) return 0;
    for (int i = 0; i < 2 * e->block; i++) e->window[i] = (float)sin(M_PI * (i + 0.5) / (2 * e->block));
    for (int i = 0; i < n / 2; i++) {
        e->cosv[i] = (float)cos(2 * M_PI * i / n);
        e->sinv[i] = (float)sin(2 * M_PI * i / n);
    }
    for (int i = 0; i < e->bins; i++) e->gain[i] = 1;
    for (int i = 0; i < BANDS; i++) e->back[i] = logf(0.05f);
    double lo = 100, hi = fmin(8000, rate * 0.45);
    for (int i = 0; i <= BANDS; i++) {
        int at = (int)lround(lo * pow(hi / lo, i / (double)BANDS) * n / rate);
        int least = i == 0 ? 1 : e->edge[i - 1] + 1;
        e->edge[i] = at > least ? at : least;
    }
    for (int i = 0, a = 0; i < e->bins; i++) {
        while (a < BANDS - 1 && i >= e->edge[a + 1]) a++;
        e->band_of[i] = a;
    }
    return 1;
}

static void remover_free(remover *e) {
    free(e->window);
    free(e->cosv);
    free(e->sinv);
    free(e->mic_prev);
    free(e->sent_prev);
    free(e->overlap);
    free(e->re);
    free(e->im);
    free(e->smear);
    free(e->power);
    free(e->gain);
    free(e->sent_power);
    free(e->band_of);
}

static void fft(remover *e, int inverse) {
    int n = e->size;
    float *re = e->re, *im = e->im;
    for (int i = 1, j = 0; i < n; i++) {
        int bit = n >> 1;
        for (; j & bit; bit >>= 1) j ^= bit;
        j ^= bit;
        if (i < j) {
            float t = re[i];
            re[i] = re[j];
            re[j] = t;
            t = im[i];
            im[i] = im[j];
            im[j] = t;
        }
    }
    for (int len = 2; len <= n; len <<= 1) {
        int half = len / 2, step = n / len;
        for (int i = 0; i < n; i += len) {
            for (int j = 0; j < half; j++) {
                float wr = e->cosv[j * step], wi = inverse ? e->sinv[j * step] : -e->sinv[j * step];
                int p = i + j, q = p + half;
                float xr = re[q] * wr - im[q] * wi, xi = re[q] * wi + im[q] * wr;
                re[q] = re[p] - xr;
                im[q] = im[p] - xi;
                re[p] += xr;
                im[p] += xi;
            }
        }
    }
    if (inverse) for (int i = 0; i < n; i++) re[i] /= (float)n;
}

static void spectrum(remover *e, const float *in, float *prev, float *power, float base) {
    memset(e->re, 0, (size_t)e->size * sizeof(float));
    memset(e->im, 0, (size_t)e->size * sizeof(float));
    for (int i = 0; i < e->block; i++) {
        e->re[i] = prev[i] * e->window[i];
        e->re[e->block + i] = in[i] * e->window[e->block + i];
        prev[i] = in[i];
    }
    fft(e, 0);
    for (int k = 0; k < e->bins; k++) power[k] = e->re[k] * e->re[k] + e->im[k] * e->im[k] + base;
}

static void outline(remover *e, const float *p, float *mean, float *out) {
    for (int b = 0; b < BANDS; b++) {
        float sum = 1e-6f;
        for (int k = e->edge[b]; k < e->edge[b + 1]; k++) sum += p[k];
        float v = logf(sum);
        mean[b] += (v - mean[b]) * 0.02f;
        out[b] = fmaxf(-3, fminf(3, v - mean[b]));
    }
}

static void track(remover *e) {
    float shape[BANDS];
    outline(e, e->power, e->mic_mean, shape);
    if (e->frames < PAST) return;
    for (int l = MIN_LAG; l <= MAX_LAG; l++) {
        const float *s = e->sent_shape[(e->now - l + 1 + PAST) % PAST];
        float dot = 0;
        for (int b = 0; b < BANDS; b++) dot += s[b] * shape[b];
        e->match[l] += (dot / BANDS - e->match[l]) * 0.004f;
    }
    float best = 0, sum = 0, sq = 0;
    int at = -1, n = MAX_LAG - MIN_LAG - 7;
    for (int l = MIN_LAG + 4; l <= MAX_LAG - 4; l++) {
        float v = e->match[l] - 0.5f * (e->match[l - 4] + e->match[l + 4]);
        sum += v;
        sq += v * v;
        if (v > best) {
            best = v;
            at = l;
        }
    }
    float mean = sum / (float)n, spread = sqrtf(fmaxf(1e-9f, sq / (float)n - mean * mean));
    if (best <= mean + 3 * spread) return;
    if (e->lag >= 0 && abs(at - e->lag) <= 1) {
        e->trust = fminf(1, e->trust + 0.02f);
    } else {
        e->trust -= 0.02f;
        if (e->trust <= 0) {
            e->lag = at;
            e->trust = 0.2f;
        }
    }
}

static void predict(remover *e) {
    if (e->lag < 0) return;
    const float *a = e->sent_power + (size_t)((e->now - e->lag + 1 + PAST) % PAST) * (size_t)e->bins;
    const float *b = e->sent_power + (size_t)((e->now - e->lag + 2 + PAST) % PAST) * (size_t)e->bins;
    const float *c = e->sent_power + (size_t)((e->now - e->lag + PAST) % PAST) * (size_t)e->bins;
    for (int k = 0; k < e->bins; k++) {
        e->smear[k] = fmaxf(e->smear[k] * TAIL, fmaxf(a[k], fmaxf(b[k], c[k])));
    }
    for (int i = 0; i < BANDS; i++) {
        float echo = 0, mic = 0;
        for (int k = e->edge[i]; k < e->edge[i + 1]; k++) {
            echo += e->smear[k];
            mic += e->power[k];
        }
        if (echo < 1e-3f) continue;
        e->back[i] += logf(mic / echo) < e->back[i] ? -0.06f : 0.03f;
        e->back[i] = fmaxf(-12, fminf(1.5f, e->back[i]));
    }
}

static void clean(remover *e, float *mic, float strength) {
    spectrum(e, mic, e->mic_prev, e->power, 1e-9f);
    track(e);
    predict(e);
    float low = powf(10, -1.6f * strength), lift[BANDS];
    for (int b = 0; b < BANDS; b++) lift[b] = expf(e->back[b]) * (1 + 5 * strength);
    for (int k = 0; k < e->bins; k++) {
        float want = 1;
        if (e->lag >= 0 && strength > 0) {
            want = fmaxf(low, 1 - e->smear[k] * lift[e->band_of[k]] / e->power[k]);
        }
        e->gain[k] += (want - e->gain[k]) * (want > e->gain[k] ? 0.6f : 0.5f);
        e->re[k] *= e->gain[k];
        e->im[k] *= e->gain[k];
        if (k > 0 && k < e->size / 2) {
            e->re[e->size - k] = e->re[k];
            e->im[e->size - k] = -e->im[k];
        }
    }
    fft(e, 1);
    for (int i = 0; i < e->block; i++) {
        mic[i] = fmaxf(-1, fminf(1, e->overlap[i] + e->re[i] * e->window[i]));
        e->overlap[i] = e->re[e->block + i] * e->window[e->block + i];
    }
}

static float safe_gain(remover *e, float wanted, float strength) {
    float limit = 16;
    if (e->lag >= 0) {
        float sum = 0;
        for (int b = 0; b < BANDS; b++) sum += expf(e->back[b]);
        limit = fmaxf(0.4f, fminf(16, (0.26f + 0.05f * strength) / sqrtf(sum / BANDS)));
    }
    e->cap += (limit - e->cap) * (limit < e->cap ? 0.05f : 0.004f);
    return fminf(wanted, e->cap);
}

static void sent(remover *e, const float *out) {
    e->now = (e->now + 1) % PAST;
    e->frames++;
    float *p = e->sent_power + (size_t)e->now * (size_t)e->bins;
    spectrum(e, out, e->sent_prev, p, 0);
    outline(e, p, e->sent_mean, e->sent_shape[e->now]);
}

static void stop_howl(breaker *h, float *b, int n) {
    double sum = 0;
    for (int i = 0; i < n; i++) sum += (double)b[i] * b[i];
    h->levels[h->pos] = (float)sqrt(sum / n);
    h->pos = (h->pos + 1) % LOOK;
    if (h->seen < LOOK) h->seen++;
    if (h->rest > 0) {
        h->rest--;
        h->seen = 0;
    } else if (h->seen >= LOOK) {
        float high = 0;
        int dips = 0;
        for (int i = 0; i < LOOK; i++) high = fmaxf(high, h->levels[i]);
        for (int i = 0; i < LOOK; i++) dips += h->levels[i] < high * 0.22f;
        if (high > LOUD * h->most && dips < LOOK / 20) {
            h->rest = REST;
            h->most = fmaxf(0.2f, h->most * 0.7f);
        }
    }
    float target = h->rest > 0 ? 0 : h->most;
    for (int i = 0; i < n; i++) {
        h->gain += (target - h->gain) * 0.004f;
        b[i] *= h->gain;
    }
}

mic_core *mic_core_create(int rate) {
    mic_core *m = calloc(1, sizeof(mic_core));
    if (!m) return NULL;
    m->rate = rate;
    m->block = rate / 100;
    m->acc = calloc((size_t)m->block, sizeof(float));
    if (!m->acc) {
        free(m);
        return NULL;
    }
    atomic_init(&m->gain, 1.0f);
    atomic_init(&m->guard, 0.6f);
    atomic_init(&m->echo_ms, -1);
    atomic_init(&m->prime, rate / 1000 * 40);
    m->howl.most = m->howl.gain = 1;
    if (!remover_init(&m->echo, rate)) {
        mic_core_destroy(m);
        return NULL;
    }
    double w = 2 * M_PI * 120.0 / rate, c = cos(w), al = sin(w) / (2 * sqrt(0.5)), a0 = 1 + al;
    m->b0 = m->b2 = (1 + c) / 2 / a0;
    m->b1 = -(1 + c) / a0;
    m->a1 = -2 * c / a0;
    m->a2 = (1 - al) / a0;
    return m;
}

void mic_core_destroy(mic_core *m) {
    if (!m) return;
    remover_free(&m->echo);
    free(m->acc);
    free(m);
}

void mic_core_set(mic_core *m, float gain, float guard) {
    atomic_store(&m->gain, gain);
    atomic_store(&m->guard, guard);
}

float mic_core_level(mic_core *m) { return atomic_load(&m->level); }
int mic_core_echo_ms(mic_core *m) { return atomic_load(&m->echo_ms); }
int mic_core_gaps(mic_core *m) { return atomic_load(&m->gaps); }
int mic_core_buffer_ms(mic_core *m) { return atomic_load(&m->prime) * 1000 / m->rate; }

static void process(mic_core *m) {
    int n = m->block;
    float strength = atomic_load(&m->guard), gain = atomic_load(&m->gain);
    float *b = m->acc;

    clean(&m->echo, b, strength);
    gain = safe_gain(&m->echo, gain, strength);

    float peak = 0;
    unsigned head = atomic_load_explicit(&m->head, memory_order_relaxed);
    unsigned tail = atomic_load_explicit(&m->tail, memory_order_acquire);
    int room = head - tail + (unsigned)n <= RING;
    for (int i = 0; i < n; i++) {
        double x = b[i];
        double y = m->b0 * x + m->b1 * m->x1 + m->b2 * m->x2 - m->a1 * m->y1 - m->a2 * m->y2;
        m->x2 = m->x1;
        m->x1 = x;
        m->y2 = m->y1;
        m->y1 = y;
        double v = y * gain, mag = fabs(v);
        if (mag > KNEE) {
            mag = KNEE + (1 - KNEE) * tanh((mag - KNEE) / (1 - KNEE));
            v = v < 0 ? -mag : mag;
        }
        if (mag > peak) peak = (float)mag;
        b[i] = (float)v;
    }
    stop_howl(&m->howl, b, n);
    sent(&m->echo, b);
    if (room) for (int i = 0; i < n; i++) m->ring[(head + (unsigned)i) & (RING - 1)] = b[i];
    if (room) atomic_store_explicit(&m->head, head + (unsigned)n, memory_order_release);
    atomic_store(&m->level, peak);
    atomic_store(&m->echo_ms, m->echo.lag < 0 ? -1 : m->echo.lag * 10);
}

void mic_core_push(mic_core *m, const float *in, int frames) {
    while (frames > 0) {
        int take = m->block - m->have;
        if (take > frames) take = frames;
        memcpy(m->acc + m->have, in, (size_t)take * sizeof(float));
        m->have += take;
        in += take;
        frames -= take;
        if (m->have == m->block) {
            process(m);
            m->have = 0;
        }
    }
}

void mic_core_pull(mic_core *m, float *out, int frames) {
    unsigned tail = atomic_load_explicit(&m->tail, memory_order_relaxed);
    unsigned head = atomic_load_explicit(&m->head, memory_order_acquire);
    int waiting = (int)(head - tail);
    int prime = atomic_load(&m->prime);

    if (!m->primed) {
        if (waiting < prime + frames) {
            memset(out, 0, (size_t)frames * sizeof(float));
            return;
        }
        m->primed = 1;
    }
    // If delay has built up, drop quiet blocks between words
    while (waiting > prime + frames + 4 * m->block) {
        float peak = 0;
        for (int i = 0; i < m->block; i++) peak = fmaxf(peak, fabsf(m->ring[(tail + (unsigned)i) & (RING - 1)]));
        if (peak >= m->loud * 0.04f && waiting < m->rate / 2) break;
        tail += (unsigned)m->block;
        waiting -= m->block;
    }
    int n = waiting < frames ? waiting : frames;
    float peak = 0;
    for (int i = 0; i < n; i++) {
        out[i] = m->ring[(tail + (unsigned)i) & (RING - 1)];
        peak = fmaxf(peak, fabsf(out[i]));
    }
    m->loud = fmaxf(peak, m->loud * 0.995f);
    if (n < frames) {
        memset(out + n, 0, (size_t)(frames - n) * sizeof(float));
        m->primed = 0;
        atomic_fetch_add(&m->gaps, 1);
        int more = prime + m->rate / 1000 * 20, most = m->rate / 1000 * 200;
        atomic_store(&m->prime, more < most ? more : most);
    }
    atomic_store_explicit(&m->tail, tail + (unsigned)n, memory_order_release);
}
