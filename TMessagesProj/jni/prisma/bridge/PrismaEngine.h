/* Modifications Copyright (C) 2026 Ettacent */

#pragma once

#include <cstdint>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

#include "prisma.h"

namespace prisma_android {

class Engine final {
public:
    explicit Engine(std::string_view grammars);
    ~Engine();

    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    std::vector<int32_t> highlight(std::u16string_view text, std::u16string_view language);
    std::vector<std::string> languages() const;
    const std::vector<std::string>& tokenNames() const { return tokenNames_; }

private:
    int32_t nameId(prisma_str name);

    prisma_highlighter* highlighter_ = nullptr;
    std::vector<std::string> tokenNames_;
    std::unordered_map<std::string, int32_t> tokenNameIds_;
    std::unordered_map<const char*, int32_t> tokenNameIdsByAddress_;
};

}
