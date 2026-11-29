package com.example.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

object AudioCodec {
    const val SAMPLE_RATE = 8000
    private const val MULAW_BIAS = 0x84
    private const val MULAW_CLIP = 32635

    private val expLut = IntArray(256).apply {
        for (i in 0..255) {
            var bit = 0
            var value = i
            while (value > 0) {
                value = value shr 1
                bit++
            }
            this[i] = (bit - 1).coerceAtLeast(0)
        }
    }

    fun pcm16ToMuLaw(pcm: ShortArray, length: Int): ByteArray {
        val out = ByteArray(length)
        for (i in 0 until length) {
            out[i] = linearToMuLawSample(pcm[i].toInt())
        }
        return out
    }

    fun muLawToPcm16(mulaw: ByteArray): ShortArray {
        val out = ShortArray(mulaw.size)
        for (i in mulaw.indices) {
            out[i] = muLawToLinearSample(mulaw[i])
        }
        return out
    }

    private fun linearToMuLawSample(sampleIn: Int): Byte {
        var sample = sampleIn
        val sign = if (sample < 0) {
            sample = -sample
            0x80
        } else {
            0
        }
        if (sample > MULAW_CLIP) sample = MULAW_CLIP
        sample += MULAW_BIAS
        val exponent = expLut[(sample shr 7) and 0xFF]
        val mantissa = (sample shr (exponent + 3)) and 0x0F
        val mulaw = (sign or (exponent shl 4) or mantissa).inv()
        return (mulaw and 0xFF).toByte()
    }

    private fun muLawToLinearSample(mulawByte: Byte): Short {
        val mulaw = mulawByte.toInt().inv() and 0xFF
        val sign = mulaw and 0x80
        val exponent = (mulaw and 0x70) shr 4
        val mantissa = mulaw and 0x0F
        var sample = ((mantissa shl 3) + MULAW_BIAS) shl exponent
        sample -= MULAW_BIAS
        return (if (sign != 0) -sample else sample).toShort()
    }

    /**
     * Software ambient noise reduction: 1st-order high-pass filter (~120 Hz) + soft noise gate
     * to attenuate wind, fan rumble, and low-level background hiss even on devices without hardware NS.
     */
    fun applyNoiseReduction(pcm: ShortArray, length: Int, prevInOut: FloatArray) {
        if (length <= 0) return
        val alpha = 0.91f
        var prevX = prevInOut[0]
        var prevY = prevInOut[1]
        var sumSq = 0.0
        for (i in 0 until length) {
            val x = pcm[i].toFloat()
            val y = alpha * (prevY + x - prevX)
            prevX = x
            prevY = y
            val clamped = y.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            pcm[i] = clamped
            sumSq += (clamped * clamped).toDouble()
        }
        prevInOut[0] = prevX
        prevInOut[1] = prevY

        val rms = sqrt(sumSq / length)
        if (rms < 220.0) {
            for (i in 0 until length) {
                pcm[i] = (pcm[i] * 0.25f).toInt().toShort()
            }
        }
    }

    /**
     * Applies either Automatic AGC leveling or Manual Gain boost with soft clipping protection.
     */
    fun applyGain(pcm: ShortArray, length: Int, automatic: Boolean, manualGain: Float): Float {
        if (length <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until length) {
            val s = pcm[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / length).toFloat()
        val gainSetting = manualGain.coerceIn(0.5f, 4.0f)
        val effectiveGain = if (automatic) {
            if (rms < 120f) {
                1.0f // Do not boost pure silence/noise floor
            } else {
                val targetRms = (4500f * gainSetting).coerceIn(2200f, 16000f)
                (targetRms / rms).coerceIn(0.5f, 4.0f)
            }
        } else {
            gainSetting
        }

        if (abs(effectiveGain - 1.0f) > 0.03f) {
            for (i in 0 until length) {
                val boosted = pcm[i] * effectiveGain
                val limited = when {
                    boosted > 30000f -> 30000f + (boosted - 30000f) * 0.15f
                    boosted < -30000f -> -30000f + (boosted + 30000f) * 0.15f
                    else -> boosted
                }
                pcm[i] = limited.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return (rms / 12000f).coerceIn(0f, 1f)
    }

    fun generateBeepPcm(freqHz: Double, durationMs: Int, amplitude: Float = 0.22f): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val env = when {
                i < count / 8 -> i.toFloat() / (count / 8).coerceAtLeast(1)
                i > count * 7 / 8 -> (count - i).toFloat() / (count / 8).coerceAtLeast(1)
                else -> 1f
            }
            val sample = sin(2.0 * PI * freqHz * i / SAMPLE_RATE) * Short.MAX_VALUE * amplitude * env
            out[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}
