#pragma once

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct TwsBytes {
    const uint8_t *data;
    size_t size;
} TwsBytes;

typedef struct TwsSink {
    void *ctx;
    void (*put)(void *ctx, const uint8_t *bytes, size_t size);
} TwsSink;

typedef struct TwrBackend {
    int32_t (*create_font)(void *ctx, const uint8_t *families, size_t families_size, float size, int32_t weight,
                           int32_t italic, const uint8_t *features, size_t features_size, float *out);
    void (*delete_font)(void *ctx, int32_t font);
    float (*text_width)(void *ctx, int32_t font, const uint8_t *text, size_t size);
    int32_t (*load_image)(void *ctx, int32_t id, const uint8_t *url, size_t size, float *w, float *h);
    void (*canvas_run)(void *ctx, int32_t id, int32_t w, int32_t h, const uint8_t *words, size_t size);
    int32_t (*canvas_read)(void *ctx, int32_t id, int32_t x, int32_t y, int32_t w, int32_t h, uint8_t *out);
    void (*canvas_release)(void *ctx, int32_t id);
} TwrBackend;

typedef struct TwsHost {
    void *ctx;
    TwrBackend renderer;
    void (*signal)(void *ctx, int32_t kind, const uint8_t *bytes, size_t size);
    void (*state)(void *ctx, int32_t bits, float delay);
    void (*layer)(void *ctx, int32_t index, int32_t version, const uint8_t *bytes, size_t size);
    void (*selectable_text)(void *ctx, const uint8_t *bytes, size_t size);
    void (*record)(void *ctx, const uint8_t *list, size_t list_size, const uint8_t *composition, size_t composition_size,
                   double clock, int32_t width, int32_t height, float dpr, double parse_ms, int32_t passes, int32_t builds);
    void (*intl)(void *ctx, const uint8_t *request, size_t size, TwsSink answer);
    void (*release)(void *ctx);
} TwsHost;

typedef struct TwsPlatform {
    double (*thread_cpu_seconds)(void);
    int32_t (*time_zone_offset)(int64_t epoch_seconds);
    void (*random)(uint8_t *out, size_t size);
} TwsPlatform;

typedef struct TwsCreate {
    TwsBytes key;
    TwsBytes html;
    TwsBytes theme;
    float width;
    float dpr;
    int32_t cpu_multiplier;
    TwsBytes locale;
    TwsBytes storage;
    TwsBytes sdk;
    TwsBytes stopped_label;
    int32_t visible;
} TwsCreate;

void tws_init(const TwsPlatform *platform);
void tws_register_resources(TwsBytes key, TwsBytes sandbox, TwsBytes validator, TwsBytes renderer);
void tws_prepare(TwsBytes key);
int64_t tws_create(const TwsCreate *params, const TwsHost *host, TwsSink error);
void tws_destroy(int64_t id);
void tws_visible(int64_t id, int32_t visible);
void tws_theme(int64_t id, TwsBytes theme);
void tws_safe_area(int64_t id, TwsBytes area);
void tws_data(int64_t id, TwsBytes data);
void tws_answer(int64_t id, int64_t request, int32_t failure, TwsBytes result, int32_t has_result);
void tws_width(int64_t id, float width);
void tws_tick(int64_t id, float ms, int32_t frame, int32_t animate, int32_t paint);
void tws_repaint(int64_t id);
void tws_touch(int64_t id, int32_t action, float x, float y, int32_t pointer, int32_t primary, int32_t mouse,
               int32_t modifiers, int32_t button);
void tws_hover(int64_t id, int32_t action, float x, float y, int32_t modifiers);
void tws_set_conformance(int32_t enabled);
void tws_set_attack_scan(int32_t enabled);
void tws_set_limits(TwsBytes json);
void tws_probe(int64_t id, TwsBytes code, TwsSink out);
int32_t tws_live_sessions(void);
double tws_clock(void);

#ifdef __cplusplus
}
#endif
