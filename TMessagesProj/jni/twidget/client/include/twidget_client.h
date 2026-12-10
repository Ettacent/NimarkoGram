#pragma once

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int64_t twc_arbiter_create(void);
void twc_arbiter_destroy(int64_t id);
int32_t twc_arbiter_down(int64_t id, double t, double x, double y, int32_t claim_x, int32_t claim_y, int32_t hold,
                         int32_t mouse, int32_t button);
int32_t twc_arbiter_move(int64_t id, double t, double x, double y);
int32_t twc_arbiter_tick(int64_t id, double t);
int32_t twc_arbiter_up(int64_t id, double t, double x, double y);
void twc_arbiter_cancel(int64_t id);
double twc_arbiter_hold_deadline(int64_t id);

int32_t twc_filter_pixels(uint8_t *pixels, int32_t width, int32_t height, size_t stride, const int32_t *kinds,
                          const float *amounts, const float *xs, const float *ys, const int32_t *colors, size_t count,
                          float scale);

#ifdef __cplusplus
}
#endif
