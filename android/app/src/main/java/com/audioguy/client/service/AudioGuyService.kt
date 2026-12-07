package com.audioguy.client.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.audioguy.client.MainActivity
import com.audioguy.client.R
import com.audioguy.client.audio.AudioConfig
import com.audioguy.client.audio.AudioGuyClient
import com.audioguy.client.audio.AudioGuyProtocol
import com.audioguy.client.audio.AudioSessionController

/**
 * Foreground service keeping full-duplex TCP PCM capture and playback alive
 * while the screen is off or the app is in the background.
 */
class AudioGuyService : Service() {

    private var client: AudioGuyClient? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var legacyFocusHeld: Boolean = false
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var voiceModeActive: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSessionAndSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val config = extractConfig(intent)
                startSession(config)
                return START_NOT_STICKY
            }

            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        AudioSessionController.setSpeakerphoneListener(null)
        client?.stop()
        client = null
        restoreAudioRouting()
        super.onDestroy()
    }

    private fun startSession(config: AudioConfig) {
        client?.stop()
        client = null
        restoreAudioRouting()

        AudioSessionController.onConnecting(config)

        val initialNotification = buildNotification(
            title = getString(R.string.notification_title_connecting),
            text = "${config.host}:${config.port}",
        )
        startForegroundCompat(initialNotification)

        configureAudioRouting(config.voiceCommunicationMode)

        val newClient = AudioGuyClient(
            config = config,
            isMicMuted = { AudioSessionController.state.value.micMuted },
            isSpeakerMuted = { AudioSessionController.state.value.speakerMuted },
            onConnected = { monoToStereoUpmix, echoCancelerActive ->
                AudioSessionController.onConnected(
                    config = config,
                    monoToStereoUpmix = monoToStereoUpmix,
                    echoCancelerActive = echoCancelerActive,
                )
                val codecLabel = if (config.opusEnabled) {
                    "Opus ${config.opusBitrate / 1000} kbps"
                } else {
                    "PCM"
                }
                val connectedNotification = buildNotification(
                    title = getString(R.string.notification_title_connected),
                    text = "${config.host}:${config.port} · $codecLabel · ${config.sampleRate} Hz · ${config.channels} ch",
                )
                getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, connectedNotification)
            },
            onTxFrame = { level, bytes ->
                AudioSessionController.updateTxStats(level, bytes)
            },
            onRxFrame = { level, bytes ->
                AudioSessionController.updateRxStats(level, bytes)
            },
            onFinished = { errorMessage ->
                AudioSessionController.setSpeakerphoneListener(null)
                restoreAudioRouting()
                AudioSessionController.onDisconnected(errorMessage)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            },
        )
        client = newClient
        newClient.start()
    }

    private fun stopSessionAndSelf() {
        AudioSessionController.setSpeakerphoneListener(null)
        val running = client
        client = null
        if (running != null) {
            running.stop()
        } else {
            restoreAudioRouting()
            AudioSessionController.onDisconnected(null)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun configureAudioRouting(voiceMode: Boolean) {
        val am = audioManager ?: return
        voiceModeActive = voiceMode
        previousAudioMode = am.mode

        val usage = if (voiceMode) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        val contentType = if (voiceMode) {
            AudioAttributes.CONTENT_TYPE_SPEECH
        } else {
            AudioAttributes.CONTENT_TYPE_MUSIC
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(contentType)
                        .build(),
                )
                .setWillPauseWhenDucked(false)
                .build()
            audioFocusRequest = focusReq
            am.requestAudioFocus(focusReq)
        } else {
            val stream = if (voiceMode) {
                AudioManager.STREAM_VOICE_CALL
            } else {
                AudioManager.STREAM_MUSIC
            }
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, stream, AudioManager.AUDIOFOCUS_GAIN)
            legacyFocusHeld = true
        }

        if (voiceMode) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            applySpeakerphone(AudioSessionController.state.value.speakerphoneOn)
            AudioSessionController.setSpeakerphoneListener { enabled ->
                applySpeakerphone(enabled)
            }
        } else {
            AudioSessionController.setSpeakerphoneListener(null)
        }
    }

    @Suppress("DEPRECATION")
    private fun applySpeakerphone(enabled: Boolean) {
        val am = audioManager ?: return
        if (!voiceModeActive) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (enabled) {
                val speaker = am.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null) {
                    am.setCommunicationDevice(speaker)
                }
            } else {
                am.clearCommunicationDevice()
            }
        } else {
            am.isSpeakerphoneOn = enabled
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioRouting() {
        val am = audioManager ?: return
        if (voiceModeActive) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.clearCommunicationDevice() }
            } else {
                runCatching { am.isSpeakerphoneOn = false }
            }
            runCatching { am.mode = previousAudioMode }
            voiceModeActive = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req ->
                runCatching { am.abandonAudioFocusRequest(req) }
            }
        } else if (legacyFocusHeld) {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
        audioFocusRequest = null
        legacyFocusHeld = false
    }

    private fun startForegroundCompat(notification: Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun ensureNotificationChannel() {
        // channels only exist on Android 8+, NotificationCompat ignores them below
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioGuyService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_audio)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                getString(R.string.notification_action_disconnect),
                disconnectIntent,
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun extractConfig(intent: Intent): AudioConfig = AudioConfig(
        host = intent.getStringExtra(EXTRA_HOST).orEmpty(),
        port = intent.getIntExtra(EXTRA_PORT, AudioGuyProtocol.DEFAULT_PORT),
        sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, AudioGuyProtocol.DEFAULT_SAMPLE_RATE),
        channels = intent.getIntExtra(EXTRA_CHANNELS, AudioGuyProtocol.DEFAULT_CHANNELS),
        frameMs = intent.getIntExtra(EXTRA_FRAME_MS, AudioGuyProtocol.DEFAULT_FRAME_MS),
        voiceCommunicationMode = intent.getBooleanExtra(EXTRA_VOICE_MODE, true),
        opusEnabled = intent.getBooleanExtra(EXTRA_OPUS_ENABLED, AudioGuyProtocol.DEFAULT_OPUS_ENABLED),
        opusBitrate = intent.getIntExtra(EXTRA_OPUS_BITRATE, AudioGuyProtocol.DEFAULT_OPUS_BITRATE),
    )

    companion object {
        private const val CHANNEL_ID = "audioguy_client_stream"
        private const val NOTIFICATION_ID = 1001

        private const val ACTION_START = "com.audioguy.client.action.START"
        private const val ACTION_STOP = "com.audioguy.client.action.STOP"

        private const val EXTRA_HOST = "extra_host"
        private const val EXTRA_PORT = "extra_port"
        private const val EXTRA_SAMPLE_RATE = "extra_sample_rate"
        private const val EXTRA_CHANNELS = "extra_channels"
        private const val EXTRA_FRAME_MS = "extra_frame_ms"
        private const val EXTRA_VOICE_MODE = "extra_voice_mode"
        private const val EXTRA_OPUS_ENABLED = "extra_opus_enabled"
        private const val EXTRA_OPUS_BITRATE = "extra_opus_bitrate"

        fun start(context: Context, config: AudioConfig) {
            val intent = Intent(context, AudioGuyService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_HOST, config.host)
                putExtra(EXTRA_PORT, config.port)
                putExtra(EXTRA_SAMPLE_RATE, config.sampleRate)
                putExtra(EXTRA_CHANNELS, config.channels)
                putExtra(EXTRA_FRAME_MS, config.frameMs)
                putExtra(EXTRA_VOICE_MODE, config.voiceCommunicationMode)
                putExtra(EXTRA_OPUS_ENABLED, config.opusEnabled)
                putExtra(EXTRA_OPUS_BITRATE, config.opusBitrate)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudioGuyService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
