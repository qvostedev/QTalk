#include "fec.h"
#include "protocol.h"

#include <algorithm>

namespace qtalk::screen {

std::vector<uint8_t> XorFec::encodeParity(
    const std::vector<const uint8_t*>& payloads,
    const std::vector<size_t>& lengths
) {
    size_t maxLen = 0;
    uint16_t xorLen = 0;
    for (size_t len : lengths) {
        maxLen = std::max(maxLen, len);
        xorLen ^= static_cast<uint16_t>(len);
    }

    std::vector<uint8_t> parity(2 + maxLen, 0);
    writeU16LE(parity.data(), xorLen);

    for (size_t i = 0; i < payloads.size(); ++i) {
        const uint8_t* src = payloads[i];
        size_t len = lengths[i];
        for (size_t b = 0; b < len; ++b) {
            parity[2 + b] ^= src[b];
        }
    }
    return parity;
}

bool XorFec::recoverMissing(
    const uint8_t* parityData,
    size_t parityLen,
    const std::vector<const uint8_t*>& presentPayloads,
    const std::vector<size_t>& presentLengths,
    std::vector<uint8_t>& outRecovered
) {
    if (!parityData || parityLen < 2) return false;
    uint16_t recoveredLen = readU16LE(parityData);
    for (size_t len : presentLengths) {
        recoveredLen ^= static_cast<uint16_t>(len);
    }

    const size_t parityBodyLen = parityLen - 2;
    if (recoveredLen > parityBodyLen || recoveredLen > QVS1_MAX_PAYLOAD) {
        return false;
    }

    outRecovered.assign(recoveredLen, 0);
    for (size_t b = 0; b < recoveredLen; ++b) {
        outRecovered[b] = parityData[2 + b];
    }
    for (size_t i = 0; i < presentPayloads.size(); ++i) {
        const uint8_t* src = presentPayloads[i];
        const size_t n = std::min<size_t>(recoveredLen, presentLengths[i]);
        for (size_t b = 0; b < n; ++b) {
            outRecovered[b] ^= src[b];
        }
    }
    return true;
}

} // namespace qtalk::screen
