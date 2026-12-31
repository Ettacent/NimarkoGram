#pragma once

#include <android/trace.h>

class ScopedTrace {
public:
    explicit ScopedTrace(const char *name) { ATrace_beginSection(name); }
    ~ScopedTrace() { ATrace_endSection(); }

    ScopedTrace(const ScopedTrace &) = delete;
    ScopedTrace &operator=(const ScopedTrace &) = delete;
};
