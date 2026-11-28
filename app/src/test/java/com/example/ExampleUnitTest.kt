package com.example

import com.example.audio.AudioCodec
import com.example.data.util.MediaAndQrUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ExampleUnitTest {
    @Test
    fun muLawRoundTripPreservesAudioSignal() {
        val input = ShortArray(200) { idx ->
            ((idx - 100) * 180).toShort()
        }
        val encoded = AudioCodec.pcm16ToMuLaw(input, input.size)
        val decoded = AudioCodec.muLawToPcm16(encoded)
        assertEquals(input.size, decoded.size)
        for (i in input.indices) {
            val diff = abs(input[i].toInt() - decoded[i].toInt())
            assertTrue("Sample $i diff too large: $diff", diff < 900)
        }
    }

    @Test
    fun phoneNormalizationAndQrParsingWork() {
        assertEquals("+959123456789", MediaAndQrUtils.normalizePhoneNumber("09 123-456-789"))
        assertEquals("+959123456789", MediaAndQrUtils.normalizePhoneNumber("+959123456789"))
        assertEquals(64, MediaAndQrUtils.sha256Hex("+959123456789").length)
        assertEquals("user_12345", MediaAndQrUtils.parseQrUserId("shwedagonptt://user/user_12345"))
        assertNull(MediaAndQrUtils.parseQrUserId("invalid://bad"))
    }
}
