#pragma once

#include <algorithm>
#include <cstdint>

extern "C" {
#include <libavutil/cpu.h>
}

namespace videoframe {

inline int decodeThreads(int width, int height) {
    const int maxThreads = std::max(1, av_cpu_count() / 2 - 1);
    if (width <= 0 || height <= 0) {
        return maxThreads;
    }
    const int64_t pixels = (int64_t) width * height;
    return (int) std::clamp<int64_t>(pixels / 2000000, 1, maxThreads);
}

}
