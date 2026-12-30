#include "MicCore.h"

#include <math.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

// Same behaviour as VoiceFilter.java and EchoGuard.java. Keep them in step.
#define WINDOW 80
#define HOLD 18
#define CLOSE 0.12f
#define KNEE 0.7f
#define RING 65536 // power of two, over a second of sound

struct mic_core {
    int rate, block;
    _Atomic float gain, guard, level;
    _Atomic int gaps, prime;

    // Used only by push
    float *acc;
    int have;
    double b0, b1, b2, a1, a2, x1, x2, y1, y2;
    float past[WINDOW];
    int pos, hold;
    float envelope, gate;

    // Shared
    float ring[RING];
    _Atomic unsigned head, tail; // head: next write, tail: next read

    // Used only by pull
    int primed;
    float loud;
};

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
    atomic_init(&m->guard, 0.3f);
    atomic_init(&m->prime, rate / 1000 * 40);
    m->hold = HOLD;
    m->gate = 1;
    double w = 2 * M_PI * 120.0 / rate, c = cos(w), al = sin(w) / (2 * sqrt(0.5)), a0 = 1 + al;
    m->b0 = m->b2 = (1 + c) / 2 / a0;
    m->b1 = -(1 + c) / a0;
    m->a1 = -2 * c / a0;
    m->a2 = (1 - al) / a0;
    return m;
}

void mic_core_destroy(mic_core *m) {
    if (!m) return;
    free(m->acc);
    free(m);
}

void mic_core_set(mic_core *m, float gain, float guard) {
    atomic_store(&m->gain, gain);
    atomic_store(&m->guard, guard);
}

float mic_core_level(mic_core *m) { return atomic_load(&m->level); }
int mic_core_gaps(mic_core *m) { return atomic_load(&m->gaps); }
int mic_core_buffer_ms(mic_core *m) { return atomic_load(&m->prime) * 1000 / m->rate; }

static void process(mic_core *m) {
    int n = m->block;
    float strength = atomic_load(&m->guard), gain = atomic_load(&m->gain);
    float *b = m->acc;

    double sum = 0;
    for (int i = 0; i < n; i++) sum += (double)b[i] * b[i];
    float level = (float)sqrt(sum / n);
    m->envelope = fmaxf(level, m->envelope * 0.85f);
    float recent = 0;
    for (int i = 0; i < WINDOW; i++) recent = fmaxf(recent, m->past[i]);
    if (m->envelope >= recent * strength * 0.35f) m->hold = HOLD;
    else if (m->hold > 0) m->hold--;
    float low = 1 - 0.85f * strength;
    float next = m->hold > 0 ? 1 : m->gate + (low - m->gate) * CLOSE;

    float peak = 0;
    unsigned head = atomic_load_explicit(&m->head, memory_order_relaxed);
    unsigned tail = atomic_load_explicit(&m->tail, memory_order_acquire);
    int room = head - tail + (unsigned)n <= RING;
    for (int i = 0; i < n; i++) {
        double x = b[i] * (m->gate + (next - m->gate) * (i + 1) / n);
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
        if (room) m->ring[(head + (unsigned)i) & (RING - 1)] = (float)v;
    }
    if (room) atomic_store_explicit(&m->head, head + (unsigned)n, memory_order_release);
    m->gate = next;
    m->pos = (m->pos + 1) % WINDOW;
    m->past[m->pos] = level * next;
    atomic_store(&m->level, peak);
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
