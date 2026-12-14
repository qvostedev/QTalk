#pragma once

#include "protocol.h"

#include <cstdint>
#include <map>
#include <optional>
#include <vector>

namespace qtalk::screen {

struct AssembledFrame {
    uint32_t frameId = 0;
    uint64_t timestampUs = 0;
    uint16_t width = 0;
    uint16_t height = 0;
    bool isKeyframe = false;
    bool hasSpsPps = false;
    std::vector<uint8_t> data;
};

struct ReassembleResult {
    std::optional<AssembledFrame> frame;
    bool requestPli = false;
    uint32_t fecRecoveredPackets = 0;
    uint32_t droppedFrames = 0;
};

// Reassembles fragmented QVS1 UDP datagrams into complete Annex-B H.264 frames.
// Maintains a strict window of <= 2 frames so latency can never accumulate.
class FrameReassembler {
public:
    static constexpr size_t MAX_ACTIVE_FRAMES = 2;
    static constexpr uint16_t MAX_PACKETS_PER_FRAME = 1024;

    ReassembleResult feedPacket(const PacketHeader& hdr, const uint8_t* payload, size_t payloadLen);
    void reset();

    bool isWaitingForKeyframe() const { return waitingForKeyframe_; }

private:
    struct FrameSlot {
        uint32_t frameId = 0;
        uint64_t timestampUs = 0;
        uint16_t width = 0;
        uint16_t height = 0;
        uint16_t pktCount = 0;
        uint8_t flags = 0;
        uint8_t fecGroupSize = QVS1_DEFAULT_FEC_GROUP;
        uint16_t receivedCount = 0;
        std::vector<bool> present;
        std::vector<std::vector<uint8_t>> packets;
        std::map<uint16_t, std::vector<uint8_t>> fecPackets; // groupIdx -> parity payload
    };

    uint32_t tryFecRecovery(FrameSlot& slot);
    AssembledFrame finalizeSlot(const FrameSlot& slot) const;

    std::map<uint32_t, FrameSlot> slots_;
    uint32_t lastEmittedFrameId_ = 0;
    bool hasEmitted_ = false;
    bool waitingForKeyframe_ = true;
};

} // namespace qtalk::screen
