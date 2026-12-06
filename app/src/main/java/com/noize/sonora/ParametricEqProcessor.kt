package com.noize.sonora

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** PCM effects live before Android's output route. Direct mode copies the PCM without modifying samples. */
class ParametricEqProcessor : BaseAudioProcessor() {
    @Volatile private var settings = PlayerSettings()
    @Volatile var peakLevel: Float = 0f
        private set
    private val maxBands = 64
    private var z1 = Array(maxBands) { DoubleArray(8) }
    private var z2 = Array(maxBands) { DoubleArray(8) }
    private var lowZ1 = DoubleArray(8)
    private var lowZ2 = DoubleArray(8)
    private var loggedDspFallback = false

    fun update(value: PlayerSettings) { settings = value }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) { clearState() }
    override fun onReset() { clearState() }

    private fun clearState() {
        z1.forEach { it.fill(0.0) }; z2.forEach { it.fill(0.0) }
        lowZ1.fill(0.0); lowZ2.fill(0.0)
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val sourcePosition = inputBuffer.position()
        try {
            processInput(inputBuffer)
        } catch (error: RuntimeException) {
            inputBuffer.position(sourcePosition)
            val peak = measurePeak(inputBuffer, inputAudioFormat.encoding)
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.put(inputBuffer)
            output.flip()
            peakLevel = peak
            if (!loggedDspFallback) {
                loggedDspFallback = true
                Log.e("SonoraAudio", "DSP block failed; passing this PCM block through unchanged", error)
            }
        }
    }

    private fun processInput(inputBuffer: java.nio.ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val cfg = settings
        if (cfg.directOutput) {
            peakLevel = measurePeak(inputBuffer, inputAudioFormat.encoding)
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.put(inputBuffer)
            output.flip()
            return
        }
        val encoding = inputAudioFormat.encoding
        val channels = inputAudioFormat.channelCount.coerceIn(1, 8)
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val byteCount = inputBuffer.remaining()
        val output = replaceOutputBuffer(byteCount)
        val sampleRate = inputAudioFormat.sampleRate.toDouble()
        val bandCount = cfg.eq.size.coerceAtMost(maxBands)
        val coefficients = Array(bandCount) { i ->
            val center = cfg.eqFrequenciesHz.getOrElse(i) { defaultFrequency(i) }.toDouble().coerceIn(20.0, sampleRate * 0.45)
            val q = cfg.eqBandQ.getOrElse(i) { 1f }.toDouble().coerceIn(0.25, 4.0)
            val type = cfg.eqBandTypes.getOrElse(i) { "Bell" }
            peaking(sampleRate, center, if (cfg.eqEnabled && !cfg.directOutput) cfg.eq[i].toDouble() else 0.0, q, type)
        }
        val bass = peaking(sampleRate, 72.0, if (!cfg.directOutput) cfg.bassBoostDb.toDouble() else 0.0, 0.72)
        val process = cfg.eqEnabled || cfg.bassBoostDb != 0f || cfg.preampDb != 0f || cfg.balance != 0f || cfg.mono || cfg.invertPhase || cfg.stereoWidth != 1f
        val gain = if (!cfg.directOutput && process) 10.0.pow(cfg.preampDb / 20.0) else 1.0
        val pan = cfg.balance.coerceIn(-1f, 1f)
        val width = cfg.stereoWidth.coerceIn(0f, 2f).toDouble()
        val frames = byteCount / (channels * bytesPerSample)
        val values = DoubleArray(channels)
        var bufferPeak = 0.0
        repeat(frames) {
            for (ch in 0 until channels) {
                var sample = if (encoding == C.ENCODING_PCM_FLOAT) inputBuffer.float.toDouble()
                    else inputBuffer.short.toDouble() / 32768.0
                if (!cfg.directOutput) {
                    if (cfg.eqEnabled) for (band in 0 until bandCount) sample = runBiquad(sample, coefficients[band], band, ch)
                    if (cfg.bassBoostDb != 0f) sample = runBiquad(sample, bass, -1, ch)
                    sample *= gain
                    if (cfg.invertPhase) sample = -sample
                }
                values[ch] = sample
                bufferPeak = maxOf(bufferPeak, kotlin.math.abs(sample))
            }
            if (!cfg.directOutput && channels >= 2) {
                var left = values[0]
                var right = values[1]
                if (cfg.mono) { val m = (left + right) * 0.5; left = m; right = m }
                else if (width != 1.0) {
                    val mid = (left + right) * 0.5; val side = (left - right) * 0.5 * width
                    left = mid + side; right = mid - side
                }
                left *= if (pan > 0) 1.0 - pan else 1.0
                right *= if (pan < 0) 1.0 + pan else 1.0
                values[0] = left; values[1] = right
            }
            for (ch in 0 until channels) {
                var out = values[ch]
                if (cfg.limiter) out = out.coerceIn(-1.0, 0.999969482421875)
                if (encoding == C.ENCODING_PCM_FLOAT) output.putFloat(out.toFloat())
                else output.putShort((out.coerceIn(-1.0, 0.999969482421875) * 32768.0).roundToInt().toShort())
            }
        }
        val consumed = frames * channels * bytesPerSample
        peakLevel = bufferPeak.coerceIn(0.0, 1.0).toFloat()
        inputBuffer.position(inputBuffer.position() + consumed)
        output.flip()
    }

    private fun measurePeak(source: java.nio.ByteBuffer, encoding: Int): Float {
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) return 0f
        val buffer = source.duplicate().order(source.order())
        var peak = 0.0
        if (encoding == C.ENCODING_PCM_FLOAT) while (buffer.remaining() >= 4) peak = maxOf(peak, kotlin.math.abs(buffer.float.toDouble()))
        else while (buffer.remaining() >= 2) peak = maxOf(peak, kotlin.math.abs(buffer.short.toDouble() / 32768.0))
        return peak.coerceIn(0.0, 1.0).toFloat()
    }

    private fun defaultFrequency(index: Int): Float = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f).getOrElse(index) { 1000f }

    private fun runBiquad(x: Double, c: Coeff, band: Int, channel: Int): Double {
        val slot = channel.coerceAtMost(7)
        val a = c.b0 * x + if (band < 0) lowZ1[slot] else z1[band][slot]
        val next1 = c.b1 * x - c.a1 * a + if (band < 0) lowZ2[slot] else z2[band][slot]
        val next2 = c.b2 * x - c.a2 * a
        if (band < 0) { lowZ1[slot] = next1; lowZ2[slot] = next2 }
        else { z1[band][slot] = next1; z2[band][slot] = next2 }
        return a
    }

    private data class Coeff(val b0: Double = 1.0, val b1: Double = 0.0, val b2: Double = 0.0, val a1: Double = 0.0, val a2: Double = 0.0)

    private fun peaking(rate: Double, center: Double, db: Double, q: Double = 1.0, type: String = "Bell"): Coeff {
        if (db == 0.0 || rate <= 0.0 || center >= rate * 0.45) return Coeff()
        val a = 10.0.pow(db / 40.0)
        val w = 2.0 * PI * center / rate
        val cw = cos(w)
        val sw = sin(w)
        if (type == "Low shelf" || type == "High shelf") {
            val slope = q.coerceIn(0.25, 4.0)
            val shelfTerm = ((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).coerceAtLeast(0.0)
            val alpha = sw / 2.0 * kotlin.math.sqrt(shelfTerm)
            val beta = 2.0 * kotlin.math.sqrt(a) * alpha
            val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
            if (type == "Low shelf") {
                b0 = a * ((a + 1) - (a - 1) * cw + beta)
                b1 = 2 * a * ((a - 1) - (a + 1) * cw)
                b2 = a * ((a + 1) - (a - 1) * cw - beta)
                a0 = (a + 1) + (a - 1) * cw + beta
                a1 = -2 * ((a - 1) + (a + 1) * cw)
                a2 = (a + 1) + (a - 1) * cw - beta
            } else {
                b0 = a * ((a + 1) + (a - 1) * cw + beta)
                b1 = -2 * a * ((a - 1) + (a + 1) * cw)
                b2 = a * ((a + 1) + (a - 1) * cw - beta)
                a0 = (a + 1) - (a - 1) * cw + beta
                a1 = 2 * ((a - 1) - (a + 1) * cw)
                a2 = (a + 1) - (a - 1) * cw - beta
            }
            return Coeff(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
        val alpha = sw / (2.0 * q)
        val a0 = 1.0 + alpha / a
        return Coeff((1 + alpha * a) / a0, (-2 * cw) / a0, (1 - alpha * a) / a0,
            (-2 * cw) / a0, (1 - alpha / a) / a0)
    }
}
