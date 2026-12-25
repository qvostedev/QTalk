package com.qvoste.qtalk

import com.qvoste.qtalk.voip.AudioProcessing
import com.qvoste.qtalk.voip.LinphoneResourceInstaller
import com.qvoste.qtalk.voip.WEBRTC_AEC_FILTER
import com.qvoste.qtalk.voip.applyNativeAudioProcessing
import org.linphone.core.Factory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeAudioProcessingTest {
    @Test
    fun appliesWebRtcAecNoiseSuppressionAndAgcFlags() {
        val resources = LinphoneResourceInstaller.install()
        val factory = Factory.instance().apply {
            topResourcesDir = resources.share.toString()
            liblinphonePluginsDir = resources.liblinphonePlugins.toString()
            mspluginsDir = resources.mediastreamerPlugins.toString()
        }
        val core = isolatedNativeCore(factory)
        try {
            assertEquals(0, core.start())
            applyNativeAudioProcessing(
                core,
                AudioProcessing(
                    echoCancellation = true,
                    noiseSuppression = true,
                    agc = true,
                    echoLimiter = false
                )
            )
            if (core.isMediaFilterSupported(WEBRTC_AEC_FILTER)) {
                assertEquals(WEBRTC_AEC_FILTER, core.echoCancellerFilterName)
            }
            assertTrue(core.isEchoCancellationEnabled)
            assertTrue(core.isNoiseSuppressionEnabled)
            assertTrue(core.isAgcEnabled)
            assertFalse(core.isEchoLimiterEnabled)
            assertEquals(0, core.config.getInt("sound", "noisegate", 1))
            assertEquals(0, core.config.getInt("sound", "echolimiter", 1))
            assertEquals(1, core.config.getInt("sound", "agc", 0))

            applyNativeAudioProcessing(
                core,
                AudioProcessing(
                    echoCancellation = false,
                    noiseSuppression = false,
                    agc = false,
                    echoLimiter = true
                )
            )
            assertFalse(core.isEchoCancellationEnabled)
            assertFalse(core.isNoiseSuppressionEnabled)
            assertFalse(core.isAgcEnabled)
            assertFalse(core.isEchoLimiterEnabled)
            assertEquals(0, core.config.getInt("sound", "noisegate", 1))
            assertEquals(0, core.config.getInt("sound", "echolimiter", 1))
            assertEquals(0, core.config.getInt("sound", "agc", 1))
        } finally {
            core.stop()
        }
    }
}
