package com.hermes.android.audio.service

import android.content.Context
import android.net.Uri
import android.telecom.DisconnectCause
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallsManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

interface VoiceTelecomHandle {
    val isActive: Boolean
    suspend fun disconnect()
}

fun interface VoiceTelecomBridge {
    fun startCall(
        scope: CoroutineScope,
        displayName: String,
        sessionTag: String,
        onRemoteDisconnect: () -> Unit,
    ): VoiceTelecomHandle
}

/**
 * Integrates [HermesVoiceService] with Jetpack `androidx.core:core-telecom` (`CallsManager`)
 * so Android treats live Gemini Voice as a VoIP communication call (BT headset button support,
 * audio focus arbitration, and call-state awareness). Falls back cleanly if Telecom registration
 * is unsupported in the current environment.
 */
class CoreTelecomBridge(
    context: Context,
) : VoiceTelecomBridge {
    private val appContext = context.applicationContext
    private val registered = AtomicBoolean(false)
    private val callsManager by lazy { CallsManager(appContext) }

    override fun startCall(
        scope: CoroutineScope,
        displayName: String,
        sessionTag: String,
        onRemoteDisconnect: () -> Unit,
    ): VoiceTelecomHandle {
        val activeFlag = AtomicBoolean(true)
        val stopTrigger = CompletableDeferred<Unit>()

        val callJob: Job = scope.launch {
            try {
                if (registered.compareAndSet(false, true)) {
                    callsManager.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
                }

                val attributes = CallAttributesCompat(
                    displayName = displayName.ifBlank { "Hermes Voice" },
                    address = Uri.parse("hermes://voice/${sessionTag.ifBlank { "live" }}"),
                    direction = CallAttributesCompat.DIRECTION_OUTGOING,
                    callType = CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
                    callCapabilities = CallAttributesCompat.SUPPORTS_SET_INACTIVE,
                )

                callsManager.addCall(
                    callAttributes = attributes,
                    onAnswer = { _ -> },
                    onDisconnect = { _ ->
                        activeFlag.set(false)
                        stopTrigger.complete(Unit)
                        onRemoteDisconnect()
                    },
                    onSetActive = {},
                    onSetInactive = {},
                ) {
                    launch {
                        runCatching { setActive() }
                        stopTrigger.await()
                        runCatching {
                            disconnect(DisconnectCause(DisconnectCause.LOCAL))
                        }
                    }
                }
            } catch (_: Throwable) {
                // Gracefully degrade if Telecom is unavailable (e.g. emulator without telecom or Robolectric).
            } finally {
                activeFlag.set(false)
            }
        }

        return object : VoiceTelecomHandle {
            override val isActive: Boolean get() = activeFlag.get()

            override suspend fun disconnect() {
                activeFlag.set(false)
                stopTrigger.complete(Unit)
                callJob.cancel()
            }
        }
    }
}
