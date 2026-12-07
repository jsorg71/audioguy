package com.audioguy.client.data

import android.content.Context
import com.audioguy.client.audio.AudioConfig
import com.audioguy.client.audio.AudioGuyProtocol

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AudioConfig = AudioConfig(
        host = prefs.getString(KEY_HOST, "") ?: "",
        port = prefs.getInt(KEY_PORT, AudioGuyProtocol.DEFAULT_PORT),
        sampleRate = prefs.getInt(KEY_SAMPLE_RATE, AudioGuyProtocol.DEFAULT_SAMPLE_RATE),
        channels = prefs.getInt(KEY_CHANNELS, AudioGuyProtocol.DEFAULT_CHANNELS),
        frameMs = prefs.getInt(KEY_FRAME_MS, AudioGuyProtocol.DEFAULT_FRAME_MS),
        voiceCommunicationMode = prefs.getBoolean(KEY_VOICE_MODE, true),
        opusEnabled = prefs.getBoolean(KEY_OPUS_ENABLED, AudioGuyProtocol.DEFAULT_OPUS_ENABLED),
        opusBitrate = prefs.getInt(KEY_OPUS_BITRATE, AudioGuyProtocol.DEFAULT_OPUS_BITRATE),
    )

    fun save(config: AudioConfig) {
        prefs.edit()
            .putString(KEY_HOST, config.host)
            .putInt(KEY_PORT, config.port)
            .putInt(KEY_SAMPLE_RATE, config.sampleRate)
            .putInt(KEY_CHANNELS, config.channels)
            .putInt(KEY_FRAME_MS, config.frameMs)
            .putBoolean(KEY_VOICE_MODE, config.voiceCommunicationMode)
            .putBoolean(KEY_OPUS_ENABLED, config.opusEnabled)
            .putInt(KEY_OPUS_BITRATE, config.opusBitrate)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "audioguy_client_settings"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_SAMPLE_RATE = "sample_rate"
        private const val KEY_CHANNELS = "channels"
        private const val KEY_FRAME_MS = "frame_ms"
        private const val KEY_VOICE_MODE = "voice_mode"
        private const val KEY_OPUS_ENABLED = "opus_enabled"
        private const val KEY_OPUS_BITRATE = "opus_bitrate"
    }
}
