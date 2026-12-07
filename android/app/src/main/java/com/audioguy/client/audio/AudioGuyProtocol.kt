package com.audioguy.client.audio

import java.io.InputStream
import java.io.OutputStream
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Wire protocol constants and helpers matching audioguy.h / audioguy_net.c.
 *
 * Frame layout (8-byte little-endian header + payload):
 *   uint16 code
 *   uint16 flags
 *   uint32 bytes
 *   byte[bytes] payload (raw S16LE PCM when code == AG_CODE_AUDIO)
 */
object AudioGuyProtocol {
    const val HEADER_BYTES = 8
    const val MAX_PAYLOAD = 1024 * 1024

    const val CODE_AUDIO = 1
    const val CODE_FORMAT = 2
    const val CODE_OPUS = 3

    const val DEFAULT_PORT = 5000
    const val DEFAULT_SAMPLE_RATE = 48000
    const val DEFAULT_CHANNELS = 2
    const val DEFAULT_FRAME_MS = 20
    const val DEFAULT_OPUS_ENABLED = true
    const val DEFAULT_OPUS_BITRATE = 64000
    const val OPUS_MAX_PACKET = 4000
    const val OPUS_MAX_FRAME_SAMPLES = 48000 * 60 / 1000

    val SUPPORTED_SAMPLE_RATES = listOf(16000, 24000, 44100, 48000)
    val OPUS_SAMPLE_RATES = listOf(8000, 12000, 16000, 24000, 48000)
    val SUPPORTED_FRAME_MS = listOf(10, 20, 40)
    val SUPPORTED_OPUS_BITRATES = listOf(24000, 32000, 64000, 96000, 128000)

    data class Header(
        val code: Int,
        val flags: Int,
        val bytes: Long,
    )

    fun encodeHeader(
        code: Int,
        flags: Int,
        bytes: Int,
        out: ByteArray = ByteArray(HEADER_BYTES),
    ): ByteArray {
        require(out.size >= HEADER_BYTES) { "Header buffer must be at least $HEADER_BYTES bytes" }
        require(bytes >= 0) { "Payload length must be non-negative: $bytes" }
        out[0] = (code and 0xFF).toByte()
        out[1] = ((code ushr 8) and 0xFF).toByte()
        out[2] = (flags and 0xFF).toByte()
        out[3] = ((flags ushr 8) and 0xFF).toByte()
        out[4] = (bytes and 0xFF).toByte()
        out[5] = ((bytes ushr 8) and 0xFF).toByte()
        out[6] = ((bytes ushr 16) and 0xFF).toByte()
        out[7] = ((bytes ushr 24) and 0xFF).toByte()
        return out
    }

    fun decodeHeader(buf: ByteArray): Header {
        require(buf.size >= HEADER_BYTES) { "Header buffer must be at least $HEADER_BYTES bytes" }
        val code = (buf[0].toInt() and 0xFF) or ((buf[1].toInt() and 0xFF) shl 8)
        val flags = (buf[2].toInt() and 0xFF) or ((buf[3].toInt() and 0xFF) shl 8)
        val bytes = (buf[4].toLong() and 0xFFL) or
            ((buf[5].toLong() and 0xFFL) shl 8) or
            ((buf[6].toLong() and 0xFFL) shl 16) or
            ((buf[7].toLong() and 0xFFL) shl 24)
        return Header(code = code, flags = flags, bytes = bytes)
    }

    fun writeMessage(
        output: OutputStream,
        code: Int,
        data: ByteArray,
        length: Int,
        flags: Int = 0,
        headerBuf: ByteArray = ByteArray(HEADER_BYTES),
    ) {
        encodeHeader(code = code, flags = flags, bytes = length, out = headerBuf)
        output.write(headerBuf, 0, HEADER_BYTES)
        if (length > 0) {
            output.write(data, 0, length)
        }
        output.flush()
    }

    fun readExact(input: InputStream, buffer: ByteArray, length: Int): Boolean {
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read <= 0) {
                return false
            }
            offset += read
        }
        return true
    }

    fun readHeader(
        input: InputStream,
        headerBuf: ByteArray = ByteArray(HEADER_BYTES),
    ): Header? {
        if (!readExact(input, headerBuf, HEADER_BYTES)) {
            return null
        }
        return decodeHeader(headerBuf)
    }

    /**
     * Duplicates each S16LE mono sample into interleaved stereo (L, R = L).
     */
    fun upmixMonoToStereoS16Le(
        mono: ByteArray,
        monoBytes: Int,
        stereoOut: ByteArray,
    ) {
        var src = 0
        var dst = 0
        while (src + 1 < monoBytes) {
            val lo = mono[src]
            val hi = mono[src + 1]
            stereoOut[dst] = lo
            stereoOut[dst + 1] = hi
            stereoOut[dst + 2] = lo
            stereoOut[dst + 3] = hi
            src += 2
            dst += 4
        }
    }

    /**
     * Computes a normalized [0f, 1f] level meter value from S16LE PCM samples using dBFS scaling.
     */
    fun computeLevel(pcmS16Le: ByteArray, length: Int): Float {
        val sampleCount = length / 2
        if (sampleCount <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = pcmS16Le[i].toInt() and 0xFF
            val hi = pcmS16Le[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sumSq += sample.toDouble() * sample.toDouble()
            i += 2
        }
        val rms = sqrt(sumSq / sampleCount) / 32768.0
        if (rms <= 1e-6) return 0f
        val db = 20.0 * log10(rms)
        // Map [-54 dBFS, 0 dBFS] -> [0f, 1f]
        return ((db + 54.0) / 54.0).toFloat().coerceIn(0f, 1f)
    }
}

data class AudioConfig(
    val host: String = "",
    val port: Int = AudioGuyProtocol.DEFAULT_PORT,
    val sampleRate: Int = AudioGuyProtocol.DEFAULT_SAMPLE_RATE,
    val channels: Int = AudioGuyProtocol.DEFAULT_CHANNELS,
    val frameMs: Int = AudioGuyProtocol.DEFAULT_FRAME_MS,
    val voiceCommunicationMode: Boolean = true,
    val opusEnabled: Boolean = AudioGuyProtocol.DEFAULT_OPUS_ENABLED,
    val opusBitrate: Int = AudioGuyProtocol.DEFAULT_OPUS_BITRATE,
) {
    val frameSamples: Int
        get() = sampleRate * frameMs / 1000

    val frameBytes: Int
        get() = frameSamples * channels * 2

    fun validate(): String? {
        if (host.isBlank()) return "Host address is required"
        if (port !in 1..65535) return "Port must be between 1 and 65535"
        if (sampleRate !in 8000..192000) return "Sample rate must be between 8000 and 192000 Hz"
        if (channels !in 1..2) return "Channels must be 1 (Mono) or 2 (Stereo)"
        if (frameMs !in 5..200) return "Frame duration must be between 5 and 200 ms"
        if (opusEnabled) {
            if (sampleRate !in AudioGuyProtocol.OPUS_SAMPLE_RATES) {
                return "Opus requires 8, 12, 16, 24, or 48 kHz sample rate"
            }
            if (frameMs !in listOf(5, 10, 20, 40, 60)) {
                return "Opus requires 5, 10, 20, 40, or 60 ms frame size"
            }
            if (opusBitrate !in 6000..510000) {
                return "Opus bitrate must be between 6000 and 510000 bps"
            }
        }
        val bytes = frameBytes
        if (bytes <= 0 || bytes > AudioGuyProtocol.MAX_PAYLOAD) {
            return "Invalid frame size: $bytes bytes"
        }
        return null
    }
}
