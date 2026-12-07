package com.audioguy.client.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream

class AudioGuyProtocolTest {

    @Test
    fun encodeAndDecodeHeader_matchesLittleEndianCLayout() {
        val encoded = AudioGuyProtocol.encodeHeader(
            code = AudioGuyProtocol.CODE_AUDIO,
            flags = 0x1234,
            bytes = 3840, // 48000 Hz * 2 ch * 2 B * 20 ms / 1000
        )

        // Expected little-endian bytes: code=1 (01 00), flags=0x1234 (34 12), bytes=0x00000F00 (00 0F 00 00)
        assertArrayEquals(
            byteArrayOf(0x01, 0x00, 0x34, 0x12, 0x00, 0x0F, 0x00, 0x00),
            encoded,
        )

        val decoded = AudioGuyProtocol.decodeHeader(encoded)
        assertEquals(AudioGuyProtocol.CODE_AUDIO, decoded.code)
        assertEquals(0x1234, decoded.flags)
        assertEquals(3840L, decoded.bytes)
    }

    @Test
    fun decodeHeader_preservesUnsignedUint32PayloadLength() {
        // 0x80000001u would be negative if decoded as signed Int.
        val raw = byteArrayOf(0x01, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x80.toByte())
        val decoded = AudioGuyProtocol.decodeHeader(raw)
        assertEquals(0x80000001L, decoded.bytes)
        assertTrue(decoded.bytes > AudioGuyProtocol.MAX_PAYLOAD)
    }

    @Test
    fun writeMessageAndReadBack_handlesFragmentedTcpReads() {
        val payload = byteArrayOf(10, 20, 30, 40, -5, -128, 127, 0)
        val out = ByteArrayOutputStream()
        AudioGuyProtocol.writeMessage(out, AudioGuyProtocol.CODE_AUDIO, payload, payload.size)

        // Simulate a stream returning only 1 byte per read().
        val oneByteAtATime = object : FilterInputStream(ByteArrayInputStream(out.toByteArray())) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                return super.read(b, off, minOf(1, len))
            }
        }

        val header = AudioGuyProtocol.readHeader(oneByteAtATime)
        assertNotNull(header)
        assertEquals(AudioGuyProtocol.CODE_AUDIO, header!!.code)
        assertEquals(0, header.flags)
        assertEquals(payload.size.toLong(), header.bytes)

        val received = ByteArray(payload.size)
        assertTrue(AudioGuyProtocol.readExact(oneByteAtATime, received, payload.size))
        assertArrayEquals(payload, received)

        // Subsequent read hits EOF cleanly.
        assertNull(AudioGuyProtocol.readHeader(oneByteAtATime))
        assertFalse(AudioGuyProtocol.readExact(oneByteAtATime, received, 1))
    }

    @Test
    fun upmixMonoToStereoS16Le_duplicatesSamples() {
        val mono = byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0x7F)
        val stereo = ByteArray(8)
        AudioGuyProtocol.upmixMonoToStereoS16Le(mono, mono.size, stereo)
        assertArrayEquals(
            byteArrayOf(0x01, 0x02, 0x01, 0x02, 0xFF.toByte(), 0x7F, 0xFF.toByte(), 0x7F),
            stereo,
        )
    }

    @Test
    fun computeLevel_silenceIsZeroAndFullScaleIsNearOne() {
        val silence = ByteArray(64)
        assertEquals(0f, AudioGuyProtocol.computeLevel(silence, silence.size), 0.0001f)

        // Full-scale S16LE square wave (+32767 = 0xFF, 0x7F)
        val loud = ByteArray(64) { idx -> if (idx % 2 == 0) 0xFF.toByte() else 0x7F }
        assertTrue(AudioGuyProtocol.computeLevel(loud, loud.size) > 0.99f)
    }

    @Test
    fun audioConfig_frameBytesAndValidation() {
        val defaultCfg = AudioConfig(host = "192.168.1.10")
        assertEquals(3840, defaultCfg.frameBytes)
        assertNull(defaultCfg.validate())

        assertNotNull(AudioConfig(host = "").validate())
        assertNotNull(AudioConfig(host = "127.0.0.1", port = 0).validate())
        assertNotNull(AudioConfig(host = "127.0.0.1", port = 70000).validate())
        assertNotNull(AudioConfig(host = "127.0.0.1", sampleRate = 44100, opusEnabled = true).validate())
        assertNull(AudioConfig(host = "127.0.0.1", sampleRate = 44100, opusEnabled = false).validate())
    }

    @Test
    fun opusEncodeAndDecode_roundTripsFrame() {
        val rate = 48000
        val channels = 2
        val frameSamples = rate * 20 / 1000
        val enc = io.github.jaredmdobson.concentus.OpusEncoder(
            rate,
            channels,
            io.github.jaredmdobson.concentus.OpusApplication.OPUS_APPLICATION_VOIP,
        )
        enc.bitrate = 64000
        val dec = io.github.jaredmdobson.concentus.OpusDecoder(rate, channels)

        val pcmIn = ShortArray(frameSamples * channels) { i ->
            (kotlin.math.sin(2.0 * Math.PI * 440.0 * (i / channels) / rate) * 16000.0).toInt().toShort()
        }
        val packet = ByteArray(AudioGuyProtocol.OPUS_MAX_PACKET)
        val encoded = enc.encode(pcmIn, 0, frameSamples, packet, 0, packet.size)
        assertTrue("Expected positive Opus packet size, got $encoded", encoded > 0)
        assertTrue("Expected compressed packet smaller than raw PCM", encoded < pcmIn.size * 2)

        val pcmOut = ShortArray(AudioGuyProtocol.OPUS_MAX_FRAME_SAMPLES * channels)
        val decodedSamples = dec.decode(packet, 0, encoded, pcmOut, 0, AudioGuyProtocol.OPUS_MAX_FRAME_SAMPLES, false)
        assertEquals(frameSamples, decodedSamples)
    }
}
