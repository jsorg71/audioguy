package com.audioguy.client.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.audioguy.client.audio.AudioConfig
import com.audioguy.client.audio.AudioGuyProtocol
import com.audioguy.client.audio.AudioSessionState
import com.audioguy.client.audio.ConnectionStatus
import com.audioguy.client.ui.theme.AudioguyClientTheme
import java.util.Locale

data class AudioguyClientFormState(
    val host: String = "",
    val portText: String = AudioGuyProtocol.DEFAULT_PORT.toString(),
    val sampleRate: Int = AudioGuyProtocol.DEFAULT_SAMPLE_RATE,
    val channels: Int = AudioGuyProtocol.DEFAULT_CHANNELS,
    val frameMs: Int = AudioGuyProtocol.DEFAULT_FRAME_MS,
    val voiceCommunicationMode: Boolean = true,
    val opusEnabled: Boolean = AudioGuyProtocol.DEFAULT_OPUS_ENABLED,
    val opusBitrate: Int = AudioGuyProtocol.DEFAULT_OPUS_BITRATE,
) {
    fun toConfig(): AudioConfig = AudioConfig(
        host = host.trim(),
        port = portText.trim().toIntOrNull() ?: -1,
        sampleRate = sampleRate,
        channels = channels,
        frameMs = frameMs,
        voiceCommunicationMode = voiceCommunicationMode,
        opusEnabled = opusEnabled,
        opusBitrate = opusBitrate,
    )

    companion object {
        fun fromConfig(config: AudioConfig): AudioguyClientFormState = AudioguyClientFormState(
            host = config.host,
            portText = config.port.toString(),
            sampleRate = config.sampleRate,
            channels = config.channels,
            frameMs = config.frameMs,
            voiceCommunicationMode = config.voiceCommunicationMode,
            opusEnabled = config.opusEnabled,
            opusBitrate = config.opusBitrate,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioguyClientScreen(
    form: AudioguyClientFormState,
    session: AudioSessionState,
    validationError: String?,
    onFormChange: (AudioguyClientFormState) -> Unit,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onToggleMicMute: () -> Unit,
    onToggleSpeakerMute: () -> Unit,
    onToggleSpeakerphone: () -> Unit,
    onDismissError: () -> Unit,
) {
    val isBusy = session.status == ConnectionStatus.CONNECTING ||
        session.status == ConnectionStatus.CONNECTED
    val displayedError = validationError ?: session.errorMessage

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Audioguy Client",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
                actions = {
                    StatusBadge(
                        status = session.status,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AnimatedVisibility(visible = displayedError != null) {
                ErrorBanner(
                    message = displayedError.orEmpty(),
                    onDismiss = onDismissError,
                )
            }

            ConnectionCard(
                form = form,
                enabled = !isBusy,
                onFormChange = onFormChange,
            )

            AudioFormatCard(
                form = form,
                enabled = !isBusy,
                onFormChange = onFormChange,
            )

            ConnectActionButton(
                status = session.status,
                onConnectClick = onConnectClick,
                onDisconnectClick = onDisconnectClick,
            )

            AudioMonitorCard(
                session = session,
                voiceMode = (session.activeConfig?.voiceCommunicationMode ?: form.voiceCommunicationMode),
                onToggleMicMute = onToggleMicMute,
                onToggleSpeakerMute = onToggleSpeakerMute,
                onToggleSpeakerphone = onToggleSpeakerphone,
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusBadge(
    status: ConnectionStatus,
    modifier: Modifier = Modifier,
) {
    val (label, containerColor, contentColor) = when (status) {
        ConnectionStatus.CONNECTED -> Triple(
            "Connected",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        ConnectionStatus.CONNECTING -> Triple(
            "Connecting…",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        ConnectionStatus.ERROR -> Triple(
            "Error",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        ConnectionStatus.DISCONNECTED -> Triple(
            "Disconnected",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss error",
                )
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    form: AudioguyClientFormState,
    enabled: Boolean,
    onFormChange: (AudioguyClientFormState) -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Server",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = form.host,
                    onValueChange = { onFormChange(form.copy(host = it)) },
                    label = { Text("Host / IP") },
                    placeholder = { Text("192.168.1.100") },
                    singleLine = true,
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.weight(1f),
                )

                OutlinedTextField(
                    value = form.portText,
                    onValueChange = { input ->
                        if (input.length <= 5 && input.all { it.isDigit() }) {
                            onFormChange(form.copy(portText = input))
                        }
                    },
                    label = { Text("Port") },
                    singleLine = true,
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.width(108.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioFormatCard(
    form: AudioguyClientFormState,
    enabled: Boolean,
    onFormChange: (AudioguyClientFormState) -> Unit,
) {
    val frameBytes = form.sampleRate * form.channels * 2 * form.frameMs / 1000

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (form.opusEnabled) "Audio Format (Opus)" else "Audio Format (PCM S16LE)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Opus Compression",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (form.opusEnabled) {
                            "Compresses audio with Opus (${form.opusBitrate / 1000} kbps)"
                        } else {
                            "Sends raw uncompressed PCM audio"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = form.opusEnabled,
                    onCheckedChange = { enableOpus ->
                        val nextRate = if (enableOpus && form.sampleRate !in AudioGuyProtocol.OPUS_SAMPLE_RATES) {
                            AudioGuyProtocol.DEFAULT_SAMPLE_RATE
                        } else {
                            form.sampleRate
                        }
                        onFormChange(form.copy(opusEnabled = enableOpus, sampleRate = nextRate))
                    },
                    enabled = enabled,
                )
            }

            if (form.opusEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Opus Bitrate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AudioGuyProtocol.SUPPORTED_OPUS_BITRATES.forEach { bps ->
                            FilterChip(
                                selected = form.opusBitrate == bps,
                                onClick = { onFormChange(form.copy(opusBitrate = bps)) },
                                enabled = enabled,
                                label = { Text("${bps / 1000}k") },
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Sample Rate",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioGuyProtocol.SUPPORTED_SAMPLE_RATES.forEach { rate ->
                        val label = when (rate) {
                            22050 -> "22.05 kHz"
                            44100 -> "44.1 kHz"
                            else -> "${rate / 1000} kHz"
                        }
                        val rateAllowed = !form.opusEnabled || rate in AudioGuyProtocol.OPUS_SAMPLE_RATES
                        FilterChip(
                            selected = form.sampleRate == rate,
                            onClick = { onFormChange(form.copy(sampleRate = rate)) },
                            enabled = enabled && rateAllowed,
                            label = { Text(label) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Channels",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = form.channels == 1,
                            onClick = { onFormChange(form.copy(channels = 1)) },
                            enabled = enabled,
                            label = { Text("Mono") },
                        )
                        FilterChip(
                            selected = form.channels == 2,
                            onClick = { onFormChange(form.copy(channels = 2)) },
                            enabled = enabled,
                            label = { Text("Stereo") },
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Frame Size",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AudioGuyProtocol.SUPPORTED_FRAME_MS.forEach { ms ->
                            FilterChip(
                                selected = form.frameMs == ms,
                                onClick = { onFormChange(form.copy(frameMs = ms)) },
                                enabled = enabled,
                                label = { Text("${ms}ms") },
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Voice Call Mode (Echo Cancel)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (form.voiceCommunicationMode) {
                            "Uses echo cancellation & voice routing to prevent feedback"
                        } else {
                            "Uses raw mic & media playback (best with headphones)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = form.voiceCommunicationMode,
                    onCheckedChange = { onFormChange(form.copy(voiceCommunicationMode = it)) },
                    enabled = enabled,
                )
            }

            Text(
                text = if (form.opusEnabled) {
                    "Opus ${form.opusBitrate / 1000} kbps · ${form.sampleRate} Hz · ${form.channels} ch · ${form.frameMs} ms"
                } else {
                    "PCM · ${form.sampleRate} Hz · ${form.channels} ch · ${form.frameMs} ms · $frameBytes B/frame"
                },
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ConnectActionButton(
    status: ConnectionStatus,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
) {
    val isConnected = status == ConnectionStatus.CONNECTED
    val isConnecting = status == ConnectionStatus.CONNECTING

    Button(
        onClick = {
            if (isConnected || isConnecting) {
                onDisconnectClick()
            } else {
                onConnectClick()
            }
        },
        colors = if (isConnected || isConnecting) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        if (isConnecting) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onError,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text("Cancel Connection", style = MaterialTheme.typography.titleMedium)
        } else if (isConnected) {
            Icon(imageVector = Icons.Filled.CallEnd, contentDescription = null)
            Spacer(modifier = Modifier.width(10.dp))
            Text("Disconnect", style = MaterialTheme.typography.titleMedium)
        } else {
            Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(modifier = Modifier.width(10.dp))
            Text("Connect", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun AudioMonitorCard(
    session: AudioSessionState,
    voiceMode: Boolean,
    onToggleMicMute: () -> Unit,
    onToggleSpeakerMute: () -> Unit,
    onToggleSpeakerphone: () -> Unit,
) {
    val isConnected = session.status == ConnectionStatus.CONNECTED

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Audio Monitor",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                if (voiceMode) {
                    FilterChip(
                        selected = session.speakerphoneOn,
                        onClick = onToggleSpeakerphone,
                        leadingIcon = {
                            Icon(
                                imageVector = if (session.speakerphoneOn) {
                                    Icons.Filled.PhoneInTalk
                                } else {
                                    Icons.Filled.Headphones
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = {
                            Text(if (session.speakerphoneOn) "Speaker" else "Earpiece")
                        },
                    )
                }
            }

            LevelMeterRow(
                label = "Mic (TX)",
                level = if (isConnected) session.txLevel else 0f,
                byteCount = session.bytesSent,
                muted = session.micMuted,
                activeIcon = Icons.Filled.Mic,
                mutedIcon = Icons.Filled.MicOff,
                muteContentDescription = if (session.micMuted) "Unmute microphone" else "Mute microphone",
                onToggleMute = onToggleMicMute,
            )

            LevelMeterRow(
                label = "Speaker (RX)",
                level = if (isConnected) session.rxLevel else 0f,
                byteCount = session.bytesReceived,
                muted = session.speakerMuted,
                activeIcon = Icons.AutoMirrored.Filled.VolumeUp,
                mutedIcon = Icons.AutoMirrored.Filled.VolumeOff,
                muteContentDescription = if (session.speakerMuted) "Unmute speaker" else "Mute speaker",
                onToggleMute = onToggleSpeakerMute,
            )

            if (isConnected && (session.echoCancelerActive || session.monoToStereoUpmix)) {
                val flags = buildList {
                    if (session.echoCancelerActive) add("AEC active")
                    if (session.monoToStereoUpmix) add("Mono mic → Stereo upmix")
                }.joinToString(" · ")
                Text(
                    text = flags,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LevelMeterRow(
    label: String,
    level: Float,
    byteCount: Long,
    muted: Boolean,
    activeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    mutedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    muteContentDescription: String,
    onToggleMute: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalIconToggleButton(
            checked = muted,
            onCheckedChange = { onToggleMute() },
        ) {
            Icon(
                imageVector = if (muted) mutedIcon else activeIcon,
                contentDescription = muteContentDescription,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (muted) "$label (Muted)" else label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = formatBytes(byteCount),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LinearProgressIndicator(
                progress = { level.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Preview(showBackground = true)
@Composable
private fun AudioguyClientDisconnectedPreview() {
    AudioguyClientTheme(dynamicColor = false) {
        AudioguyClientScreen(
            form = AudioguyClientFormState(host = "192.168.1.50"),
            session = AudioSessionState(),
            validationError = null,
            onFormChange = {},
            onConnectClick = {},
            onDisconnectClick = {},
            onToggleMicMute = {},
            onToggleSpeakerMute = {},
            onToggleSpeakerphone = {},
            onDismissError = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun AudioguyClientConnectedPreview() {
    AudioguyClientTheme(darkTheme = true, dynamicColor = false) {
        AudioguyClientScreen(
            form = AudioguyClientFormState(host = "192.168.1.50"),
            session = AudioSessionState(
                status = ConnectionStatus.CONNECTED,
                activeConfig = AudioConfig(host = "192.168.1.50"),
                txLevel = 0.62f,
                rxLevel = 0.45f,
                bytesSent = 2_450_000L,
                bytesReceived = 2_448_000L,
                echoCancelerActive = true,
                monoToStereoUpmix = true,
            ),
            validationError = null,
            onFormChange = {},
            onConnectClick = {},
            onDisconnectClick = {},
            onToggleMicMute = {},
            onToggleSpeakerMute = {},
            onToggleSpeakerphone = {},
            onDismissError = {},
        )
    }
}
