package com.audioguy.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.audioguy.client.audio.AudioConfig
import com.audioguy.client.audio.AudioSessionController
import com.audioguy.client.data.SettingsStore
import com.audioguy.client.service.AudioGuyService
import com.audioguy.client.ui.AudioguyClientFormState
import com.audioguy.client.ui.AudioguyClientScreen
import com.audioguy.client.ui.theme.AudioguyClientTheme

class MainActivity : ComponentActivity() {

    private lateinit var settingsStore: SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        settingsStore = SettingsStore(this)

        setContent {
            AudioguyClientTheme {
                val initialConfig = remember { settingsStore.load() }
                var form by remember { mutableStateOf(AudioguyClientFormState.fromConfig(initialConfig)) }
                var validationError by rememberSaveable { mutableStateOf<String?>(null) }
                var pendingConnectConfig by remember { mutableStateOf<AudioConfig?>(null) }

                val session by AudioSessionController.state.collectAsStateWithLifecycle()

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) { results ->
                    val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
                        hasRecordAudioPermission()
                    val configToStart = pendingConnectConfig
                    pendingConnectConfig = null
                    if (micGranted && configToStart != null) {
                        validationError = null
                        AudioGuyService.start(this, configToStart)
                    } else if (!micGranted) {
                        validationError = "Microphone permission is required for full-duplex audio."
                    }
                }

                AudioguyClientScreen(
                    form = form,
                    session = session,
                    validationError = validationError,
                    onFormChange = { updated ->
                        form = updated
                        validationError = null
                        val parsedPort = updated.portText.trim().toIntOrNull()
                        if (parsedPort != null && parsedPort in 1..65535) {
                            settingsStore.save(updated.toConfig())
                        }
                    },
                    onConnectClick = {
                        val config = form.toConfig()
                        val error = config.validate()
                        if (error != null) {
                            validationError = error
                            return@AudioguyClientScreen
                        }
                        validationError = null
                        settingsStore.save(config)
                        AudioSessionController.clearError()

                        val missingPermissions = buildList {
                            if (!hasRecordAudioPermission()) {
                                add(Manifest.permission.RECORD_AUDIO)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !hasNotificationPermission()
                            ) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }

                        if (missingPermissions.isNotEmpty()) {
                            pendingConnectConfig = config
                            permissionLauncher.launch(missingPermissions.toTypedArray())
                        } else {
                            AudioGuyService.start(this, config)
                        }
                    },
                    onDisconnectClick = {
                        AudioGuyService.stop(this)
                    },
                    onToggleMicMute = {
                        AudioSessionController.setMicMuted(!session.micMuted)
                    },
                    onToggleSpeakerMute = {
                        AudioSessionController.setSpeakerMuted(!session.speakerMuted)
                    },
                    onToggleSpeakerphone = {
                        AudioSessionController.setSpeakerphoneOn(!session.speakerphoneOn)
                    },
                    onDismissError = {
                        validationError = null
                        AudioSessionController.clearError()
                    },
                )
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}
