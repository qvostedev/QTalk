#pragma once

#include <cstdint>

namespace qtalk::screen {

struct HostStats {
    uint32_t width = 0;
    uint32_t height = 0;
    uint32_t targetFps = 60;
    uint32_t encodedFps = 0;
    uint32_t kbps = 0;
    uint32_t viewerCount = 0;
    uint32_t pliCount = 0;
    char encoderName[32] = {};
    char captureName[32] = {};
};

struct ViewerStats {
    uint32_t width = 0;
    uint32_t height = 0;
    uint32_t decodedFps = 0;
    uint32_t renderedFps = 0;
    uint32_t kbps = 0;
    uint32_t packetLossCount = 0;
    uint32_t fecRecoveredCount = 0;
    uint32_t pliSentCount = 0;
    uint32_t rttMs = 0;
    uint32_t stalledMs = 0;
    char decoderName[32] = {};
    char renderName[32] = {};
};

} // namespace qtalk::screen
