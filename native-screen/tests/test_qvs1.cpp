#include "../src/core/fec.h"
#include "../src/core/protocol.h"
#include "../src/core/reassembler.h"
#include "../src/core/transport.h"

#include <atomic>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <iostream>
#include <thread>
#include <vector>

#define CHECK(cond) do { \
    if (!(cond)) { \
        std::cerr << "CHECK FAILED at " << __FILE__ << ":" << __LINE__ << ": " #cond << "\n"; \
        std::exit(1); \
    } \
} while (0)

using namespace qtalk::screen;

static void testHeaderRoundTrip() {
    PacketHeader in{};
    in.type = static_cast<uint8_t>(PacketType::VIDEO_DATA);
    in.flags = FLAG_KEYFRAME | FLAG_SPS_PPS;
    in.fecGroupSize = 8;
    in.frameId = 42;
    in.pktIdx = 3;
    in.pktCount = 12;
    in.width = 1920;
    in.height = 1080;
    in.timestampUs = 1234567890123ULL;

    uint8_t buf[QVS1_HEADER_SIZE];
    encodeHeader(in, buf);

    PacketHeader out{};
    CHECK(decodeHeader(buf, sizeof(buf), out));
    CHECK(out.magic == QVS1_MAGIC);
    CHECK(out.type == in.type);
    CHECK(out.flags == in.flags);
    CHECK(out.fecGroupSize == in.fecGroupSize);
    CHECK(out.frameId == in.frameId);
    CHECK(out.pktIdx == in.pktIdx);
    CHECK(out.pktCount == in.pktCount);
    CHECK(out.width == in.width);
    CHECK(out.height == in.height);
    CHECK(out.timestampUs == in.timestampUs);
    std::cout << "[PASS] testHeaderRoundTrip\n";
}

static void testFecSinglePacketRecovery() {
    std::vector<std::vector<uint8_t>> pkts(4);
    pkts[0] = {1, 2, 3, 4, 5, 6};
    pkts[1] = {10, 20, 30, 40};
    pkts[2] = {0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF, 0x11};
    pkts[3] = {9, 8, 7, 6, 5};

    std::vector<const uint8_t*> ptrs;
    std::vector<size_t> lens;
    for (const auto& p : pkts) {
        ptrs.push_back(p.data());
        lens.push_back(p.size());
    }
    auto parity = XorFec::encodeParity(ptrs, lens);

    // Drop packet 2 (different length from others!) and recover it.
    std::vector<const uint8_t*> presentPtrs = {pkts[0].data(), pkts[1].data(), pkts[3].data()};
    std::vector<size_t> presentLens = {pkts[0].size(), pkts[1].size(), pkts[3].size()};
    std::vector<uint8_t> recovered;
    CHECK(XorFec::recoverMissing(parity.data(), parity.size(), presentPtrs, presentLens, recovered));
    CHECK(recovered == pkts[2]);
    std::cout << "[PASS] testFecSinglePacketRecovery\n";
}

static void testReassemblerFecAndPli() {
    FrameReassembler r;
    CHECK(r.isWaitingForKeyframe());

    // Build a synthetic 3-packet keyframe (frameId = 1).
    std::vector<uint8_t> full(3000);
    for (size_t i = 0; i < full.size(); ++i) full[i] = static_cast<uint8_t>((i * 37) & 0xFF);

    const uint16_t pktCount = 3;
    std::vector<const uint8_t*> ptrs = {full.data(), full.data() + 1200, full.data() + 2400};
    std::vector<size_t> lens = {1200, 1200, 600};
    auto parity = XorFec::encodeParity(ptrs, lens);

    PacketHeader h{};
    h.type = static_cast<uint8_t>(PacketType::VIDEO_DATA);
    h.flags = FLAG_KEYFRAME | FLAG_SPS_PPS;
    h.fecGroupSize = 8;
    h.frameId = 1;
    h.pktCount = pktCount;
    h.width = 1600;
    h.height = 900;
    h.timestampUs = 1000;

    // Deliver packets 2 and 0 out of order (drop packet 1!).
    h.pktIdx = 2;
    auto res = r.feedPacket(h, ptrs[2], lens[2]);
    CHECK(!res.frame.has_value());

    h.pktIdx = 0;
    res = r.feedPacket(h, ptrs[0], lens[0]);
    CHECK(!res.frame.has_value());

    // Now deliver FEC parity -> should recover packet 1 and emit complete frame!
    PacketHeader fh = h;
    fh.type = static_cast<uint8_t>(PacketType::VIDEO_FEC);
    fh.pktIdx = 0;
    res = r.feedPacket(fh, parity.data(), parity.size());
    CHECK(res.frame.has_value());
    CHECK(res.fecRecoveredPackets == 1);
    CHECK(!res.requestPli);
    CHECK(res.frame->data == full);
    CHECK(!r.isWaitingForKeyframe());

    // Now simulate unrecoverable loss on frameId = 2 (only 1 of 2 packets arrives),
    // then frameId = 3 (P-frame) arrives completely -> should detect gap, drop, and request PLI!
    PacketHeader p2{};
    p2.type = static_cast<uint8_t>(PacketType::VIDEO_DATA);
    p2.flags = FLAG_NONE;
    p2.frameId = 2;
    p2.pktIdx = 0;
    p2.pktCount = 2;
    uint8_t dummy[100] = {1};
    res = r.feedPacket(p2, dummy, sizeof(dummy));
    CHECK(!res.frame.has_value());

    PacketHeader p3 = p2;
    p3.frameId = 3;
    p3.pktIdx = 0;
    p3.pktCount = 1;
    res = r.feedPacket(p3, dummy, sizeof(dummy));
    CHECK(!res.frame.has_value());
    CHECK(res.requestPli);
    CHECK(r.isWaitingForKeyframe());
    std::cout << "[PASS] testReassemblerFecAndPli\n";
}

static void testUdpLoopbackTransport() {
    std::atomic<int> pliReceived{0};
    UdpVideoHost host;
    CHECK(host.start(0, [&] { pliReceived.fetch_add(1); }));
    const uint16_t port = host.port();
    CHECK(port > 0);

    std::atomic<int> framesReceived{0};
    std::vector<uint8_t> lastPayload;
    UdpVideoViewer viewer;
    CHECK(viewer.start("127.0.0.1", port, [&](AssembledFrame&& f) {
        lastPayload = std::move(f.data);
        framesReceived.fetch_add(1);
    }));

    // Wait for HELLO to register viewer and trigger initial PLI.
    for (int i = 0; i < 30 && host.viewerCount() == 0; ++i) {
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
    CHECK(host.viewerCount() == 1);
    CHECK(pliReceived.load() >= 1);

    // Send 1 keyframe (20 KB -> 17 UDP packets + 3 FEC packets) and 2 P-frames.
    std::vector<uint8_t> keyframe(20000);
    for (size_t i = 0; i < keyframe.size(); ++i) keyframe[i] = static_cast<uint8_t>(i & 0xFF);
    CHECK(host.sendFrame(keyframe.data(), keyframe.size(), 1920, 1080, true, steadyNowUs()) == 1);

    std::vector<uint8_t> pframe(5000, 0x5A);
    CHECK(host.sendFrame(pframe.data(), pframe.size(), 1920, 1080, false, steadyNowUs()) == 1);
    CHECK(host.sendFrame(pframe.data(), pframe.size(), 1920, 1080, false, steadyNowUs()) == 1);

    for (int i = 0; i < 50 && framesReceived.load() < 3; ++i) {
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
    CHECK(framesReceived.load() == 3);
    CHECK(lastPayload == pframe);

    viewer.stop();
    host.stop();
    std::cout << "[PASS] testUdpLoopbackTransport (frames=" << framesReceived.load()
              << ", rttMs=" << viewer.rttMs() << ")\n";
}

int main() {
    testHeaderRoundTrip();
    testFecSinglePacketRecovery();
    testReassemblerFecAndPli();
    testUdpLoopbackTransport();
    std::cout << "ALL QVS1 TESTS PASSED\n";
    return 0;
}
