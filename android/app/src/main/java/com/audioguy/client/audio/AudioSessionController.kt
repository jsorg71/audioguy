package com.audioguy.client.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class AudioSessionState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeConfig: AudioConfig? = null,
    val errorMessage: String? = null,
    val micMuted: Boolean = false,
    val speakerMuted: Boolean = false,
    val speakerphoneOn: Boolean = true,
    val txLevel: Float = 0f,
    val rxLevel: Float = 0f,
    val bytesSent: Long = 0L,
    val bytesReceived: Long = 0L,
    val monoToStereoUpmix: Boolean = false,
    val echoCancelerActive: Boolean = false,
)

/**
 * Shared in-process state holder bridging AudioGuyService and the Compose UI.
 */
object AudioSessionController {
    private val _state = MutableStateFlow(AudioSessionState())
    val state: StateFlow<AudioSessionState> = _state.asStateFlow()

    @Volatile
    private var speakerphoneListener: ((Boolean) -> Unit)? = null

    fun setSpeakerphoneListener(listener: ((Boolean) -> Unit)?) {
        speakerphoneListener = listener
    }

    fun onConnecting(config: AudioConfig) {
        _state.update {
            it.copy(
                status = ConnectionStatus.CONNECTING,
                activeConfig = config,
                errorMessage = null,
                txLevel = 0f,
                rxLevel = 0f,
                bytesSent = 0L,
                bytesReceived = 0L,
                monoToStereoUpmix = false,
                echoCancelerActive = false,
            )
        }
    }

    fun onConnected(
        config: AudioConfig,
        monoToStereoUpmix: Boolean,
        echoCancelerActive: Boolean,
    ) {
        _state.update {
            it.copy(
                status = ConnectionStatus.CONNECTED,
                activeConfig = config,
                errorMessage = null,
                monoToStereoUpmix = monoToStereoUpmix,
                echoCancelerActive = echoCancelerActive,
            )
        }
    }

    fun onDisconnected(errorMessage: String? = null) {
        _state.update {
            it.copy(
                status = if (errorMessage != null) ConnectionStatus.ERROR else ConnectionStatus.DISCONNECTED,
                errorMessage = errorMessage,
                txLevel = 0f,
                rxLevel = 0f,
                monoToStereoUpmix = false,
                echoCancelerActive = false,
            )
        }
    }

    fun clearError() {
        _state.update {
            if (it.status == ConnectionStatus.ERROR) {
                it.copy(status = ConnectionStatus.DISCONNECTED, errorMessage = null)
            } else {
                it.copy(errorMessage = null)
            }
        }
    }

    fun updateTxStats(level: Float, deltaBytes: Long) {
        _state.update {
            it.copy(
                txLevel = level,
                bytesSent = it.bytesSent + deltaBytes,
            )
        }
    }

    fun updateRxStats(level: Float, deltaBytes: Long) {
        _state.update {
            it.copy(
                rxLevel = level,
                bytesReceived = it.bytesReceived + deltaBytes,
            )
        }
    }

    fun setMicMuted(muted: Boolean) {
        _state.update {
            it.copy(
                micMuted = muted,
                txLevel = if (muted) 0f else it.txLevel,
            )
        }
    }

    fun setSpeakerMuted(muted: Boolean) {
        _state.update {
            it.copy(
                speakerMuted = muted,
                rxLevel = if (muted) 0f else it.rxLevel,
            )
        }
    }

    fun setSpeakerphoneOn(enabled: Boolean) {
        _state.update { it.copy(speakerphoneOn = enabled) }
        speakerphoneListener?.invoke(enabled)
    }
}
