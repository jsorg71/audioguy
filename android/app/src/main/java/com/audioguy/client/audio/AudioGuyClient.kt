package com.audioguy.client.audio

import android.annotation.SuppressLint
import android.os.Build
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Log
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Arrays
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * Full-duplex TCP PCM audio engine equivalent to client/audioguy_client.c.
 *
 * Connects to an audioguy server over TCP (with TCP_NODELAY), then runs
 * dedicated real-time capture (AudioRecord -> TCP) and playback (TCP -> AudioTrack)
 * threads until stopped or the peer closes the connection.
 */
class AudioGuyClient(
    private val config: AudioConfig,
    private val isMicMuted: () -> Boolean,
    private val isSpeakerMuted: () -> Boolean,
    private val onConnected: (monoToStereoUpmix: Boolean, echoCancelerActive: Boolean) -> Unit,
    private val onTxFrame: (level: Float, bytes: Long) -> Unit,
    private val onRxFrame: (level: Float, bytes: Long) -> Unit,
    private val onFinished: (errorMessage: String?) -> Unit,
) {
    private val stopped = AtomicBoolean(false)
    private val firstError = AtomicReference<String?>(null)

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var sessionThread: Thread? = null

    fun start() {
        sessionThread = thread(name = "audioguy-client-session", isDaemon = false) {
            runSession()
        }
    }

    fun stop() {
        stopped.set(true)
        closeSocketQuietly()
        stopAudioQuietly()
    }

    private fun recordError(message: String) {
        if (!stopped.get()) {
            firstError.compareAndSet(null, message)
        }
    }

    private fun runSession() {
        var echoCanceler: AcousticEchoCanceler? = null
        var noiseSuppressor: NoiseSuppressor? = null

        try {
            val sck = Socket()
            socket = sck
            sck.tcpNoDelay = true
            sck.connect(InetSocketAddress(config.host.trim(), config.port), CONNECT_TIMEOUT_MS)

            if (stopped.get()) {
                return
            }

            val captureSetup = openAudioRecord(config)
                ?: throw IOException("Unable to initialize microphone (${config.sampleRate} Hz, ${config.channels} ch)")
            val record = captureSetup.audioRecord
            audioRecord = record

            var aecActive = false
            if (config.voiceCommunicationMode) {
                val sessionId = record.audioSessionId
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply {
                        enabled = true
                        aecActive = enabled
                    }
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply {
                        enabled = true
                    }
                }
            }

            val track = openAudioTrack(config)
                ?: throw IOException("Unable to initialize audio playback (${config.sampleRate} Hz, ${config.channels} ch)")
            audioTrack = track

            if (stopped.get()) {
                return
            }

            onConnected(captureSetup.monoToStereoUpmix, aecActive)

            val rxQueue = LinkedBlockingDeque<RxFrame>(MAX_RX_QUEUE_FRAMES)
            val captureThread = thread(name = "audioguy-client-capture") {
                runCaptureLoop(sck, record, captureSetup.monoToStereoUpmix)
            }
            val rxThread = thread(name = "audioguy-client-rx") {
                runRxLoop(sck, rxQueue)
            }
            val playThread = thread(name = "audioguy-client-play") {
                runPlayLoop(track, rxQueue)
            }

            captureThread.join()
            rxThread.join()
            playThread.join()
        } catch (e: Exception) {
            if (!stopped.get()) {
                Log.w(TAG, "Session error", e)
                recordError(e.message ?: e.javaClass.simpleName)
            }
        } finally {
            stopped.set(true)
            closeSocketQuietly()
            runCatching { echoCanceler?.release() }
            runCatching { noiseSuppressor?.release() }
            releaseAudioQuietly()
            onFinished(firstError.get())
        }
    }

    private fun runCaptureLoop(
        sck: Socket,
        record: AudioRecord,
        monoToStereoUpmix: Boolean,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val frameSamples = config.frameSamples
        val frameBytes = config.frameBytes
        val readBytes = if (monoToStereoUpmix) frameBytes / 2 else frameBytes
        val readBuf = ByteArray(readBytes)
        val sendBuf = if (monoToStereoUpmix) ByteArray(frameBytes) else readBuf
        val headerBuf = ByteArray(AudioGuyProtocol.HEADER_BYTES)
        val opusEncoder = if (config.opusEnabled) {
            OpusEncoder(
                config.sampleRate,
                config.channels,
                OpusApplication.OPUS_APPLICATION_VOIP,
            ).apply {
                bitrate = config.opusBitrate
                complexity = ANDROID_OPUS_COMPLEXITY
            }
        } else {
            null
        }
        val pcmShorts = if (opusEncoder != null) ShortArray(frameSamples * config.channels) else null
        val opusOut = if (opusEncoder != null) ByteArray(AudioGuyProtocol.OPUS_MAX_PACKET) else null

        try {
            val output = sck.getOutputStream()
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Microphone failed to start recording")
            }

            var lastMeterUpdateNs = 0L
            var pendingBytes = 0L

            while (!stopped.get()) {
                var offset = 0
                while (offset < readBytes && !stopped.get()) {
                    val n = record.read(readBuf, offset, readBytes - offset, AudioRecord.READ_BLOCKING)
                    if (n < 0) {
                        if (!stopped.get()) {
                            throw IOException("AudioRecord read error: $n")
                        }
                        return
                    }
                    if (n == 0) {
                        continue
                    }
                    offset += n
                }
                if (stopped.get()) break

                val muted = isMicMuted()
                val level = if (muted) {
                    Arrays.fill(sendBuf, 0.toByte())
                    0f
                } else {
                    if (monoToStereoUpmix) {
                        AudioGuyProtocol.upmixMonoToStereoS16Le(readBuf, readBytes, sendBuf)
                    }
                    AudioGuyProtocol.computeLevel(sendBuf, frameBytes)
                }

                val wireBytes: Int
                if (opusEncoder != null && pcmShorts != null && opusOut != null) {
                    for (i in pcmShorts.indices) {
                        val lo = sendBuf[i * 2].toInt() and 0xFF
                        val hi = sendBuf[i * 2 + 1].toInt()
                        pcmShorts[i] = ((hi shl 8) or lo).toShort()
                    }
                    val encoded = opusEncoder.encode(
                        pcmShorts,
                        0,
                        frameSamples,
                        opusOut,
                        0,
                        opusOut.size,
                    )
                    if (encoded < 0) {
                        throw IOException("Opus encode error: $encoded")
                    }
                    AudioGuyProtocol.writeMessage(
                        output = output,
                        code = AudioGuyProtocol.CODE_OPUS,
                        data = opusOut,
                        length = encoded,
                        headerBuf = headerBuf,
                    )
                    wireBytes = encoded
                } else {
                    AudioGuyProtocol.writeMessage(
                        output = output,
                        code = AudioGuyProtocol.CODE_AUDIO,
                        data = sendBuf,
                        length = frameBytes,
                        headerBuf = headerBuf,
                    )
                    wireBytes = frameBytes
                }

                pendingBytes += wireBytes
                val nowNs = System.nanoTime()
                if (nowNs - lastMeterUpdateNs >= METER_INTERVAL_NS) {
                    onTxFrame(level, pendingBytes)
                    pendingBytes = 0L
                    lastMeterUpdateNs = nowNs
                }
            }
        } catch (e: Exception) {
            if (!stopped.get()) {
                Log.w(TAG, "Capture thread ended with error", e)
                recordError("Send failed: ${e.message ?: e.javaClass.simpleName}")
            }
        } finally {
            stopped.set(true)
            closeSocketQuietly()
            runCatching { record.stop() }
        }
    }

    private class RxFrame(
        val code: Int,
        val data: ByteArray,
    )

    private fun runRxLoop(
        sck: Socket,
        rxQueue: LinkedBlockingDeque<RxFrame>,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val headerBuf = ByteArray(AudioGuyProtocol.HEADER_BYTES)

        try {
            val input = sck.getInputStream()

            while (!stopped.get()) {
                val hdr = AudioGuyProtocol.readHeader(input, headerBuf) ?: break
                if (hdr.bytes > AudioGuyProtocol.MAX_PAYLOAD) {
                    throw IOException("Payload too big: ${hdr.bytes} bytes")
                }
                val payloadLen = hdr.bytes.toInt()
                if (payloadLen <= 0) {
                    continue
                }
                val payload = ByteArray(payloadLen)
                if (!AudioGuyProtocol.readExact(input, payload, payloadLen)) {
                    break
                }
                if (hdr.code == AudioGuyProtocol.CODE_AUDIO || hdr.code == AudioGuyProtocol.CODE_OPUS) {
                    val frame = RxFrame(hdr.code, payload)
                    while (!rxQueue.offerLast(frame)) {
                        // Drop oldest queued frame so playback never falls behind.
                        rxQueue.pollFirst()
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped.get()) {
                Log.w(TAG, "RX thread ended with error", e)
                recordError("Receive failed: ${e.message ?: e.javaClass.simpleName}")
            }
        } finally {
            stopped.set(true)
            closeSocketQuietly()
        }
    }

    private fun runPlayLoop(
        track: AudioTrack,
        rxQueue: LinkedBlockingDeque<RxFrame>,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var opusDecoder: OpusDecoder? = null
        var decodedShorts: ShortArray? = null
        var decodedPcm: ByteArray? = null

        try {
            track.play()

            var lastMeterUpdateNs = 0L
            var pendingBytes = 0L

            while (!stopped.get()) {
                val frame = rxQueue.pollFirst(50, TimeUnit.MILLISECONDS) ?: continue
                val payloadBuf = frame.data
                val payloadLen = payloadBuf.size

                var pcmData: ByteArray? = null
                var pcmLen = 0
                if (frame.code == AudioGuyProtocol.CODE_AUDIO && payloadLen > 0) {
                    pcmData = payloadBuf
                    pcmLen = payloadLen
                } else if (frame.code == AudioGuyProtocol.CODE_OPUS && payloadLen > 0) {
                    val dec = opusDecoder ?: OpusDecoder(config.sampleRate, config.channels).also {
                        opusDecoder = it
                    }
                    val shorts = decodedShorts
                        ?: ShortArray(AudioGuyProtocol.OPUS_MAX_FRAME_SAMPLES * config.channels).also {
                            decodedShorts = it
                        }
                    val pcm = decodedPcm
                        ?: ByteArray(AudioGuyProtocol.OPUS_MAX_FRAME_SAMPLES * config.channels * 2).also {
                            decodedPcm = it
                        }
                    val decSamples = dec.decode(
                        payloadBuf,
                        0,
                        payloadLen,
                        shorts,
                        0,
                        AudioGuyProtocol.OPUS_MAX_FRAME_SAMPLES,
                        false,
                    )
                    if (decSamples < 0) {
                        throw IOException("Opus decode error: $decSamples")
                    }
                    val totalShorts = decSamples * config.channels
                    for (i in 0 until totalShorts) {
                        val s = shorts[i].toInt()
                        pcm[i * 2] = (s and 0xFF).toByte()
                        pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                    }
                    pcmData = pcm
                    pcmLen = totalShorts * 2
                }

                if (pcmData != null && pcmLen > 0) {
                    val muted = isSpeakerMuted()
                    val level = if (muted) {
                        0f
                    } else {
                        AudioGuyProtocol.computeLevel(pcmData, pcmLen)
                    }

                    if (!muted) {
                        var offset = 0
                        while (offset < pcmLen && !stopped.get()) {
                            val written = track.write(
                                pcmData,
                                offset,
                                pcmLen - offset,
                                AudioTrack.WRITE_BLOCKING,
                            )
                            if (written < 0) {
                                if (!stopped.get()) {
                                    throw IOException("AudioTrack write error: $written")
                                }
                                return
                            }
                            if (written == 0) {
                                break
                            }
                            offset += written
                        }
                    }

                    pendingBytes += payloadLen
                    val nowNs = System.nanoTime()
                    if (nowNs - lastMeterUpdateNs >= METER_INTERVAL_NS) {
                        onRxFrame(level, pendingBytes)
                        pendingBytes = 0L
                        lastMeterUpdateNs = nowNs
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped.get()) {
                Log.w(TAG, "Play thread ended with error", e)
                recordError("Receive failed: ${e.message ?: e.javaClass.simpleName}")
            }
        } finally {
            stopped.set(true)
            closeSocketQuietly()
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
        }
    }

    private data class CaptureSetup(
        val audioRecord: AudioRecord,
        val monoToStereoUpmix: Boolean,
    )

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(cfg: AudioConfig): CaptureSetup? {
        val preferredSource = if (cfg.voiceCommunicationMode) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        // First attempt exact requested channel count.
        val requestedMask = if (cfg.channels == 2) {
            AudioFormat.CHANNEL_IN_STEREO
        } else {
            AudioFormat.CHANNEL_IN_MONO
        }
        tryCreateAudioRecord(preferredSource, cfg.sampleRate, requestedMask, cfg.frameBytes)?.let {
            return CaptureSetup(audioRecord = it, monoToStereoUpmix = false)
        }

        // If VOICE_COMMUNICATION + stereo failed, try MIC + stereo before falling back to mono.
        if (cfg.channels == 2 && preferredSource != MediaRecorder.AudioSource.MIC) {
            tryCreateAudioRecord(
                MediaRecorder.AudioSource.MIC,
                cfg.sampleRate,
                AudioFormat.CHANNEL_IN_STEREO,
                cfg.frameBytes,
            )?.let {
                return CaptureSetup(audioRecord = it, monoToStereoUpmix = false)
            }
        }

        // Many phones/emulators only expose mono mic capture; upmix mono -> stereo to match peer.
        if (cfg.channels == 2) {
            tryCreateAudioRecord(
                preferredSource,
                cfg.sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                cfg.frameBytes / 2,
            )?.let {
                return CaptureSetup(audioRecord = it, monoToStereoUpmix = true)
            }
            if (preferredSource != MediaRecorder.AudioSource.MIC) {
                tryCreateAudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    cfg.sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    cfg.frameBytes / 2,
                )?.let {
                    return CaptureSetup(audioRecord = it, monoToStereoUpmix = true)
                }
            }
        }

        return null
    }

    @SuppressLint("MissingPermission")
    private fun tryCreateAudioRecord(
        source: Int,
        sampleRate: Int,
        channelMask: Int,
        frameBytes: Int,
    ): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return null
        val bufferSize = max(minBuf, frameBytes * 2)
        return try {
            val record = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build(),
                )
                .setBufferSizeInBytes(bufferSize)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.d(TAG, "AudioRecord attempt failed (source=$source, mask=$channelMask): ${e.message}")
            null
        }
    }

    private fun openAudioTrack(cfg: AudioConfig): AudioTrack? {
        val channelMask = if (cfg.channels == 2) {
            AudioFormat.CHANNEL_OUT_STEREO
        } else {
            AudioFormat.CHANNEL_OUT_MONO
        }
        val minBuf = AudioTrack.getMinBufferSize(
            cfg.sampleRate,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return null
        val bufferSize = max(minBuf, cfg.frameBytes * 2)

        val attributes = AudioAttributes.Builder()
            .setUsage(
                if (cfg.voiceCommunicationMode) {
                    AudioAttributes.USAGE_VOICE_COMMUNICATION
                } else {
                    AudioAttributes.USAGE_MEDIA
                },
            )
            .setContentType(
                if (cfg.voiceCommunicationMode) {
                    AudioAttributes.CONTENT_TYPE_SPEECH
                } else {
                    AudioAttributes.CONTENT_TYPE_MUSIC
                },
            )
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(cfg.sampleRate)
            .setChannelMask(channelMask)
            .build()

        return try {
            val builder = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            val track = builder.build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track
            } else {
                track.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack init failed: ${e.message}")
            null
        }
    }

    private fun closeSocketQuietly() {
        val sck = socket ?: return
        runCatching { sck.shutdownInput() }
        runCatching { sck.shutdownOutput() }
        runCatching { sck.close() }
    }

    private fun stopAudioQuietly() {
        runCatching { audioRecord?.stop() }
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
        }
    }

    private fun releaseAudioQuietly() {
        val rec = audioRecord
        audioRecord = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }

        val trk = audioTrack
        audioTrack = null
        runCatching {
            trk?.pause()
            trk?.flush()
            trk?.stop()
            trk?.release()
        }
    }

    companion object {
        private const val TAG = "AudioGuyClient"
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val METER_INTERVAL_NS = 50_000_000L // ~20 Hz UI updates
        private const val MAX_RX_QUEUE_FRAMES = 3
        private const val ANDROID_OPUS_COMPLEXITY = 4
    }
}
