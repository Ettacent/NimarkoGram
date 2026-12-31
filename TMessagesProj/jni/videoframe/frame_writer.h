#pragma once


#include <cstddef>
#include <cstdint>
#include <vector>

#include "../gifvideo/sws_context_holder.h"

struct AVFrame;
struct AVCodecContext;

namespace videoframe {

struct PlanarView {
    const uint8_t *data[3] = {};
    int stride[3] = {};
    int width = 0;
    int height = 0;
};

struct PlanarImage {
    std::vector<uint8_t> memory;
    PlanarView view;

    void allocate(int width, int height, int bytesPerSample);
};

enum class YuvMatrix { Bt601, Bt709, Bt2020 };

YuvMatrix matrixOf(int avColorSpace);

bool isFullRange(const AVFrame *frame);

struct FrameScratch {
    PlanarImage planes[2];
    SwsContextHolder sws;
};

bool writeFrameRgba(FrameScratch &scratch, const AVFrame *frame, const AVCodecContext *codec, uint8_t *pixels,
                    int stride, int width, int height);

bool writeI420Rgba(const PlanarView &src, YuvMatrix matrix, bool fullRange, uint8_t *pixels, int stride);

size_t i420Size(int width, int height);

bool writeFrameI420(FrameScratch &scratch, const AVFrame *frame, int rotation, uint8_t *dst, size_t capacity);

}
