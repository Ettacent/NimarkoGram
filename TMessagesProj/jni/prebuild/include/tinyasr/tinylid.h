#ifndef TINYLID_H
#define TINYLID_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct TinylidModel TinylidModel;

TinylidModel *tinylid_load(const uint8_t *model, size_t len);
void tinylid_free(TinylidModel *m);

uint32_t tinylid_num_languages(const TinylidModel *m);
const char *tinylid_language(const TinylidModel *m, uint32_t i);

int32_t tinylid_predict(const TinylidModel *m, const float *audio, size_t n, uint32_t sample_rate,
                        int32_t exact, float *probs_out);

void tinylid_set_threads(TinylidModel *m, uint32_t threads);

typedef void (*tinylid_task)(void *ctx, size_t i);
typedef void (*tinylid_parallel_for)(void *user, size_t n, tinylid_task task, void *ctx);
void tinylid_set_parallel_for(TinylidModel *m, tinylid_parallel_for parallel_for, void *user, uint32_t threads);

int32_t tinylid_predict_parallel(const TinylidModel *m, const float *audio, size_t n, uint32_t sample_rate,
                                 int32_t exact, float *probs_out);

int32_t tinylid_restrict(const TinylidModel *m, const float *probs, const char *langs, float *out);

int32_t tinylid_set_vad(TinylidModel *m, const uint8_t *vad, size_t len);

int64_t tinylid_speech(const TinylidModel *m, const float *audio, size_t n, float *out);

int32_t tinylid_log_mel(const TinylidModel *m, const float *audio, size_t n, uint32_t sample_rate,
                        float *out);

#ifdef __wasm__
uint8_t *tinylid_alloc(size_t len);
void tinylid_dealloc(uint8_t *p, size_t len);
#endif

#ifdef __cplusplus
}
#endif

#endif
