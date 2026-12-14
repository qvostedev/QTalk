#include "reassembler.h"
#include "fec.h"

#include <algorithm>

namespace qtalk::screen {

void FrameReassembler::reset() {
    slots_.clear();
    lastEmittedFrameId_ = 0;
    hasEmitted_ = false;
    waitingForKeyframe_ = true;
}

ReassembleResult FrameReassembler::feedPacket(
    const PacketHeader& hdr,
    const uint8_t* payload,
    size_t payloadLen
) {
    ReassembleResult result;
    const auto ptype = static_cast<PacketType>(hdr.type);
    if (ptype != PacketType::VIDEO_DATA && ptype != PacketType::VIDEO_FEC) {
        return result;
    }
    if (hdr.pktCount == 0 || hdr.pktCount > MAX_PACKETS_PER_FRAME) {
        return result;
    }
    if (payloadLen > QVS1_MAX_PAYLOAD + 2) {
        return result;
    }

    // Ignore packets belonging to frames already emitted or older than last emitted.
    if (hasEmitted_ && static_cast<int32_t>(hdr.frameId - lastEmittedFrameId_) <= 0) {
        return result;
    }

    const bool isKey = (hdr.flags & FLAG_KEYFRAME) != 0;
    // While waiting for a keyframe, skip non-keyframe packets completely.
    if (waitingForKeyframe_ && !isKey) {
        return result;
    }

    auto it = slots_.find(hdr.frameId);
    if (it == slots_.end()) {
        // Evict oldest incomplete frames if window exceeds MAX_ACTIVE_FRAMES.
        while (slots_.size() >= MAX_ACTIVE_FRAMES) {
            auto oldest = slots_.begin();
            if (static_cast<int32_t>(hdr.frameId - oldest->first) <= 0) {
                // Incoming packet is older than everything in our window; ignore it.
                return result;
            }
            slots_.erase(oldest);
            result.droppedFrames++;
            waitingForKeyframe_ = true;
            result.requestPli = true;
        }
        // If we just dropped a frame and are now waiting for a keyframe, skip this packet unless it's a keyframe.
        if (waitingForKeyframe_ && !isKey) {
            return result;
        }

        FrameSlot slot;
        slot.frameId = hdr.frameId;
        slot.timestampUs = hdr.timestampUs;
        slot.width = hdr.width;
        slot.height = hdr.height;
        slot.pktCount = hdr.pktCount;
        slot.flags = hdr.flags;
        slot.fecGroupSize = hdr.fecGroupSize > 0 ? hdr.fecGroupSize : QVS1_DEFAULT_FEC_GROUP;
        slot.present.assign(hdr.pktCount, false);
        slot.packets.resize(hdr.pktCount);
        it = slots_.emplace(hdr.frameId, std::move(slot)).first;
    }

    FrameSlot& slot = it->second;
    if (hdr.pktCount != slot.pktCount) {
        return result;
    }

    if (ptype == PacketType::VIDEO_DATA) {
        if (hdr.pktIdx >= slot.pktCount) return result;
        if (!slot.present[hdr.pktIdx]) {
            slot.packets[hdr.pktIdx].assign(payload, payload + payloadLen);
            slot.present[hdr.pktIdx] = true;
            slot.receivedCount++;
        }
    } else {
        // VIDEO_FEC: pktIdx is the FEC group index.
        if (slot.fecPackets.find(hdr.pktIdx) == slot.fecPackets.end()) {
            slot.fecPackets.emplace(hdr.pktIdx, std::vector<uint8_t>(payload, payload + payloadLen));
        }
    }

    if (slot.receivedCount < slot.pktCount && !slot.fecPackets.empty()) {
        result.fecRecoveredPackets += tryFecRecovery(slot);
    }

    if (slot.receivedCount == slot.pktCount) {
        // Check if there was a frame gap since the last emitted frame.
        if (hasEmitted_ && !isKey && hdr.frameId != lastEmittedFrameId_ + 1) {
            // Frame gap on a P-frame -> decoder reference is broken; drop and request PLI.
            slots_.erase(it);
            waitingForKeyframe_ = true;
            result.droppedFrames++;
            result.requestPli = true;
            return result;
        }

        // Drop any older incomplete frames sitting before this completed frame.
        for (auto oldIt = slots_.begin(); oldIt != it;) {
            oldIt = slots_.erase(oldIt);
            result.droppedFrames++;
            if (!isKey) {
                result.requestPli = true;
            }
        }

        AssembledFrame assembled = finalizeSlot(slot);
        lastEmittedFrameId_ = slot.frameId;
        hasEmitted_ = true;
        if (isKey) {
            waitingForKeyframe_ = false;
        }
        slots_.erase(it);
        result.frame = std::move(assembled);
    }

    return result;
}

uint32_t FrameReassembler::tryFecRecovery(FrameSlot& slot) {
    uint32_t recovered = 0;
    const uint16_t groupSize = slot.fecGroupSize;
    if (groupSize == 0) return 0;

    for (auto fecIt = slot.fecPackets.begin(); fecIt != slot.fecPackets.end();) {
        const uint16_t groupIdx = fecIt->first;
        const uint16_t start = static_cast<uint16_t>(groupIdx * groupSize);
        if (start >= slot.pktCount) {
            fecIt = slot.fecPackets.erase(fecIt);
            continue;
        }
        const uint16_t end = std::min<uint16_t>(slot.pktCount, static_cast<uint16_t>(start + groupSize));

        int missingIdx = -1;
        int missingCount = 0;
        for (uint16_t i = start; i < end; ++i) {
            if (!slot.present[i]) {
                missingIdx = i;
                missingCount++;
            }
        }

        if (missingCount == 0) {
            fecIt = slot.fecPackets.erase(fecIt);
            continue;
        }

        if (missingCount == 1 && missingIdx >= 0) {
            std::vector<const uint8_t*> presentPtrs;
            std::vector<size_t> presentLens;
            presentPtrs.reserve(end - start - 1);
            presentLens.reserve(end - start - 1);
            for (uint16_t i = start; i < end; ++i) {
                if (i == static_cast<uint16_t>(missingIdx)) continue;
                presentPtrs.push_back(slot.packets[i].data());
                presentLens.push_back(slot.packets[i].size());
            }

            std::vector<uint8_t> recoveredPkt;
            if (XorFec::recoverMissing(
                    fecIt->second.data(),
                    fecIt->second.size(),
                    presentPtrs,
                    presentLens,
                    recoveredPkt
                )) {
                slot.packets[missingIdx] = std::move(recoveredPkt);
                slot.present[missingIdx] = true;
                slot.receivedCount++;
                recovered++;
                fecIt = slot.fecPackets.erase(fecIt);
                continue;
            }
        }
        ++fecIt;
    }
    return recovered;
}

AssembledFrame FrameReassembler::finalizeSlot(const FrameSlot& slot) const {
    AssembledFrame frame;
    frame.frameId = slot.frameId;
    frame.timestampUs = slot.timestampUs;
    frame.width = slot.width;
    frame.height = slot.height;
    frame.isKeyframe = (slot.flags & FLAG_KEYFRAME) != 0;
    frame.hasSpsPps = (slot.flags & FLAG_SPS_PPS) != 0;

    size_t totalSize = 0;
    for (const auto& p : slot.packets) totalSize += p.size();
    frame.data.reserve(totalSize);
    for (const auto& p : slot.packets) {
        frame.data.insert(frame.data.end(), p.begin(), p.end());
    }
    return frame;
}

} // namespace qtalk::screen
