#ifndef MIC_CORE_H
#define MIC_CORE_H

#ifdef __cplusplus
extern "C" {
#endif

/// Voice processing and buffering for iOS. push() and pull() are safe on the audio thread:
/// they never allocate or lock. One thread may push while another pulls.
typedef struct mic_core mic_core;

mic_core *mic_core_create(int sample_rate);
void mic_core_destroy(mic_core *m);
void mic_core_set(mic_core *m, float gain, float guard);
void mic_core_push(mic_core *m, const float *in, int frames);
void mic_core_pull(mic_core *m, float *out, int frames);
float mic_core_level(mic_core *m);
int mic_core_gaps(mic_core *m);
int mic_core_buffer_ms(mic_core *m);
/// Learned echo delay, or -1 while unknown.
int mic_core_echo_ms(mic_core *m);

#ifdef __cplusplus
}
#endif

#endif
