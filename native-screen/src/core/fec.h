#pragma once

#include <cstdint>
#include <vector>

namespace qtalk::screen {

// Simple 1-parity XOR FEC over a group of up to K variable-length data payloads.
// Each FEC packet stores a 2-byte XOR of payload lengths followed by XOR of payload bytes.
// Allows zero-latency recovery of any single missing packet in a group.
class XorFec {
public:
    // Build parity payload from a contiguous slice of data packets [start, end).
    static std::vector<uint8_t> encodeParity(
        const std::vector<const uint8_t*>& payloads,
        const std::vector<size_t>& lengths
    );

    // Recover the single missing packet given the parity payload and the other K-1 present packets.
    static bool recoverMissing(
        const uint8_t* parityData,
        size_t parityLen,
        const std::vector<const uint8_t*>& presentPayloads,
        const std::vector<size_t>& presentLengths,
        std::vector<uint8_t>& outRecovered
    );
};

} // namespace qtalk::screen
