#pragma once

#include <cstdint>
#include <cstring>

namespace qtalk::screen {

// Wire protocol magic: "QVS1" (QTalk Video Stream v1)
inline constexpr uint32_t QVS1_MAGIC = 0x31535651u; // 'Q','V','S','1' in little-endian
inline constexpr size_t QVS1_HEADER_SIZE = 28;
inline constexpr size_t QVS1_MAX_PAYLOAD = 1200; // MTU-safe over LAN, Wi-Fi, VPN/WireGuard/Tailscale
inline constexpr size_t QVS1_MAX_DATAGRAM = QVS1_HEADER_SIZE + QVS1_MAX_PAYLOAD;
inline constexpr uint8_t QVS1_DEFAULT_FEC_GROUP = 8; // 1 XOR parity packet per 8 data packets

enum class PacketType : uint8_t {
    VIDEO_DATA = 1,
    VIDEO_FEC  = 2,
    HELLO      = 3,
    KEEPALIVE  = 4,
    PLI        = 5, // Picture Loss Indication (request immediate IDR keyframe)
    BYE        = 6,
    PING       = 7,
    PONG       = 8
};

enum PacketFlags : uint8_t {
    FLAG_NONE     = 0,
    FLAG_KEYFRAME = 1 << 0,
    FLAG_SPS_PPS  = 1 << 1
};

// Packed little-endian wire header (28 bytes)
struct PacketHeader {
    uint32_t magic = QVS1_MAGIC;
    uint8_t  type = 0;
    uint8_t  flags = 0;
    uint8_t  fecGroupSize = QVS1_DEFAULT_FEC_GROUP;
    uint8_t  reserved = 0;
    uint32_t frameId = 0;
    uint16_t pktIdx = 0;      // For VIDEO_DATA: 0..pktCount-1; for VIDEO_FEC: group index 0..
    uint16_t pktCount = 0;    // Total VIDEO_DATA packets in this frame
    uint16_t width = 0;
    uint16_t height = 0;
    uint64_t timestampUs = 0;
};

inline void writeU16LE(uint8_t* dst, uint16_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
}

inline void writeU32LE(uint8_t* dst, uint32_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
    dst[2] = static_cast<uint8_t>((v >> 16) & 0xFFu);
    dst[3] = static_cast<uint8_t>((v >> 24) & 0xFFu);
}

inline void writeU64LE(uint8_t* dst, uint64_t v) {
    for (int i = 0; i < 8; ++i) {
        dst[i] = static_cast<uint8_t>((v >> (i * 8)) & 0xFFu);
    }
}

inline uint16_t readU16LE(const uint8_t* src) {
    return static_cast<uint16_t>(src[0]) | (static_cast<uint16_t>(src[1]) << 8);
}

inline uint32_t readU32LE(const uint8_t* src) {
    return static_cast<uint32_t>(src[0]) |
           (static_cast<uint32_t>(src[1]) << 8) |
           (static_cast<uint32_t>(src[2]) << 16) |
           (static_cast<uint32_t>(src[3]) << 24);
}

inline uint64_t readU64LE(const uint8_t* src) {
    uint64_t v = 0;
    for (int i = 0; i < 8; ++i) {
        v |= static_cast<uint64_t>(src[i]) << (i * 8);
    }
    return v;
}

inline void encodeHeader(const PacketHeader& h, uint8_t* out) {
    writeU32LE(out + 0, h.magic);
    out[4] = h.type;
    out[5] = h.flags;
    out[6] = h.fecGroupSize;
    out[7] = h.reserved;
    writeU32LE(out + 8, h.frameId);
    writeU16LE(out + 12, h.pktIdx);
    writeU16LE(out + 14, h.pktCount);
    writeU16LE(out + 16, h.width);
    writeU16LE(out + 18, h.height);
    writeU64LE(out + 20, h.timestampUs);
}

inline bool decodeHeader(const uint8_t* data, size_t len, PacketHeader& out) {
    if (len < QVS1_HEADER_SIZE) return false;
    uint32_t magic = readU32LE(data + 0);
    if (magic != QVS1_MAGIC) return false;
    out.magic = magic;
    out.type = data[4];
    out.flags = data[5];
    out.fecGroupSize = data[6];
    out.reserved = data[7];
    out.frameId = readU32LE(data + 8);
    out.pktIdx = readU16LE(data + 12);
    out.pktCount = readU16LE(data + 14);
    out.width = readU16LE(data + 16);
    out.height = readU16LE(data + 18);
    out.timestampUs = readU64LE(data + 20);
    return true;
}

} // namespace qtalk::screen
