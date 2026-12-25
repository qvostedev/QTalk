package com.qvoste.qtalk.voip

import org.linphone.core.Core

internal const val WEBRTC_AEC_FILTER = "MSWebRTCAEC"

internal fun applyNativeAudioProcessing(core: Core, processing: AudioProcessing) {
    if (core.isMediaFilterSupported(WEBRTC_AEC_FILTER)) {
        core.echoCancellerFilterName = WEBRTC_AEC_FILTER
    }
    core.isEchoCancellationEnabled = processing.echoCancellation
    core.isEchoLimiterEnabled = false
    core.isNoiseSuppressionEnabled = processing.noiseSuppression
    core.isAgcEnabled = processing.agc

    val config = core.config
    config.setInt("sound", "echocancellation", if (processing.echoCancellation) 1 else 0)
    config.setInt("sound", "echolimiter", 0)
    config.setInt("sound", "noise_suppression", if (processing.noiseSuppression) 1 else 0)
    config.setInt("sound", "noisegate", 0)
    config.setInt("sound", "agc", if (processing.agc) 1 else 0)

    core.calls.forEach { call ->
        call.isEchoCancellationEnabled = processing.echoCancellation
    }
}
