#include "../src/core/engine.h"

#include <chrono>
#include <cstdlib>
#include <iostream>
#include <thread>
#include <vector>

using namespace qtalk::screen;

int main() {
    ScreenHostSession host;
    if (!host.start(1600, 60, 6000)) {
        std::cerr << "Failed to start ScreenHostSession\n";
        return 1;
    }
    const uint16_t port = host.port();
    std::cout << "Host started on UDP port " << port << "\n";

    ScreenViewerSession viewer;
    if (!viewer.start("127.0.0.1", port)) {
        std::cerr << "Failed to start ScreenViewerSession\n";
        host.stop();
        return 1;
    }

    std::vector<uint8_t> frameBuf(1600 * 900 * 4);
    uint64_t seq = 0;
    int copiedFrames = 0;
    int w = 0, h = 0;

    auto start = std::chrono::steady_clock::now();
    for (int sec = 1; sec <= 4; ++sec) {
        auto endSec = start + std::chrono::seconds(sec);
        while (std::chrono::steady_clock::now() < endSec) {
            if (viewer.copyLatestFrame(seq, frameBuf.data(), frameBuf.size(), w, h)) {
                copiedFrames++;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(4));
        }
        auto hs = host.stats();
        auto vs = viewer.stats();
        std::cout << "[t=" << sec << "s] HOST(" << hs.captureName << "/" << hs.encoderName
                  << " " << hs.width << "x" << hs.height
                  << " fps=" << hs.encodedFps << " kbps=" << hs.kbps
                  << " viewers=" << hs.viewerCount << " pli=" << hs.pliCount << ") | "
                  << "VIEWER(" << vs.decoderName << " " << vs.width << "x" << vs.height
                  << " decFps=" << vs.decodedFps << " kbps=" << vs.kbps
                  << " rtt=" << vs.rttMs << "ms loss=" << vs.packetLossCount
                  << " fec=" << vs.fecRecoveredCount << " stalled=" << vs.stalledMs
                  << "ms copied=" << copiedFrames << ")\n";
    }

    auto finalVs = viewer.stats();
    viewer.stop();
    host.stop();

    if (copiedFrames < 30 || finalVs.width == 0 || finalVs.height == 0) {
        std::cerr << "FAILED: too few decoded frames (" << copiedFrames << ")\n";
        return 1;
    }
    std::cout << "LOOPBACK E2E PASSED (copiedFrames=" << copiedFrames << ")\n";
    return 0;
}
