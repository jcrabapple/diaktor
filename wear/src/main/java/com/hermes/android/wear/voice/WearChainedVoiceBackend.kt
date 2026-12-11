package com.hermes.android.wear.voice

import com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.audio.chained.StreamingSttSession
import com.hermes.android.audio.chained.StreamingTtsSession
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.decodeDataUrlAudio
import com.hermes.android.audio.chained.openHermesStreamingStt
import com.hermes.android.audio.chained.openHermesStreamingTts
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.wear.data.PairedWatchHost
import com.hermes.android.wear.data.WearPreferencesSnapshot
import com.hermes.android.wear.data.WearVoiceProfile
import kotlinx.coroutines.CancellationException

/**
 * Wear OS chained-only voice backend (`WAVE8_WEAR_SPEC.md` §3.1.1 `D8`, §4.1.3 `D11`).
 *
 * Propagates `activeProfile.wireName` (`"default"` | `"voice"`) across:
 * - Streaming STT (`/api/audio/transcribe-stream?profile=<p>`) + batch WAV fallback (`/api/audio/transcribe?profile=<p>`)
 * - Agent turn (`session.create`/`session.resume`/`prompt.submit`/`session.interrupt` via [ChainedVoiceTurnRunner])
 * - Streaming PCM TTS (`/api/audio/speak-stream?profile=<p>`) + sentence HTTP fallback (`/api/audio/speak?profile=<p>`)
 * - Warm model leases (`/api/audio/{tts,stt}-lease?profile=<p>`, `lease = "diaktor:wear"`)
 */
class WearChainedVoiceBackend(
    private val restClient: HermesRestClient,
    private val gatewayClient: JsonRpcGatewayClient,
    private val turnRunner: ChainedVoiceTurnRunner,
    private val streamingPcmPlayer: AndroidStreamingMediaPcmPlayer,
    private val snapshotProvider: suspend () -> WearPreferencesSnapshot,
    private val routeBadgeProvider: () -> WearAudioRouteBadge = { WearAudioRouteBadge.WATCH_SPEAKER },
    private val onSessionResolved: (profile: WearVoiceProfile, runtimeSessionId: String, storedSessionId: String) -> Unit = { _, _, _ -> },
    private val onTurnCompleted: (profile: WearVoiceProfile, userTranscript: String, assistantReply: String) -> Unit = { _, _, _ -> },
) : ChainedVoiceBackend {

    private data class ActiveContext(
        val host: PairedWatchHost,
        val endpoint: EndpointDescriptor,
        val profile: WearVoiceProfile,
        val preferredSessionId: String?,
    )

    private suspend fun requireActiveContext(): ActiveContext {
        val snap = snapshotProvider()
        val host = snap.pairedHost ?: throw IllegalStateException("Watch is not paired to a Hermes host.")
        val endpoint = host.endpoints.firstOrNull()
            ?: throw IllegalStateException("No endpoint configured for paired Hermes host.")
        val profile = snap.effectiveProfile
        return ActiveContext(
            host = host,
            endpoint = endpoint,
            profile = profile,
            preferredSessionId = snap.lastSessionIdFor(profile),
        )
    }

    override suspend fun transcribeWav(wavBytes: ByteArray): String {
        val ctx = requireActiveContext()
        val resp = restClient.transcribeAudio(
            serverId = ctx.host.serverId,
            endpoint = ctx.endpoint,
            wavBytes = wavBytes,
            profile = ctx.profile.wireName,
            allowInsecureLan = ctx.host.allowInsecureLan,
        )
        return resp.transcript.trim()
    }

    override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String =
        streamAgentReply(transcript) { _, full -> onPartialReply(full) }

    override suspend fun streamAgentReply(
        transcript: String,
        onToolActivity: (List<String>) -> Unit,
        onDelta: (delta: String, fullSoFar: String) -> Unit,
    ): String {
        val ctx = requireActiveContext()
        val reply = turnRunner.streamAgentReply(
            profile = ctx.profile.wireName,
            preferredSessionId = ctx.preferredSessionId,
            transcript = transcript,
            onSessionResolved = { runtimeSid, storedSid ->
                onSessionResolved(ctx.profile, runtimeSid, storedSid)
            },
            onToolActivity = onToolActivity,
            onDelta = onDelta,
        )
        if (reply.isNotBlank()) {
            onTurnCompleted(ctx.profile, transcript, reply)
        }
        return reply
    }

    override suspend fun synthesizeSpeech(text: String): SynthesizedAudio? {
        if (routeBadgeProvider() == WearAudioRouteBadge.CAPTIONS_ONLY) {
            return null
        }
        val ctx = requireActiveContext()
        val resp = restClient.speakText(
            serverId = ctx.host.serverId,
            endpoint = ctx.endpoint,
            text = text,
            profile = ctx.profile.wireName,
            allowInsecureLan = ctx.host.allowInsecureLan,
        )
        return decodeDataUrlAudio(resp.dataUrl, resp.mimeType)
    }

    override suspend fun acquireVoiceLeases() {
        setVoiceLeases(active = true)
    }

    override suspend fun releaseVoiceLeases() {
        setVoiceLeases(active = false)
    }

    private suspend fun setVoiceLeases(active: Boolean) {
        val ctx = try {
            requireActiveContext()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }
        try {
            restClient.setTtsLease(
                serverId = ctx.host.serverId,
                endpoint = ctx.endpoint,
                lease = LEASE_NAME,
                active = active,
                profile = ctx.profile.wireName,
                allowInsecureLan = ctx.host.allowInsecureLan,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort lease hint
        }
        try {
            restClient.setSttLease(
                serverId = ctx.host.serverId,
                endpoint = ctx.endpoint,
                lease = LEASE_NAME,
                active = active,
                profile = ctx.profile.wireName,
                allowInsecureLan = ctx.host.allowInsecureLan,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort lease hint
        }
    }

    override suspend fun interruptAgentTurn() {
        val snap = runCatching { snapshotProvider() }.getOrNull() ?: return
        val profile = snap.effectiveProfile
        val attached = turnRunner.getAttachedSession(profile.wireName)
        val sid = attached?.runtimeSessionId
            ?: snap.lastSessionIdFor(profile)
            ?: return
        if (sid.isBlank() || sid == "live" || ChainedVoiceTurnRunner.isOfflinePlaceholderSessionId(sid)) {
            return
        }
        try {
            gatewayClient.interruptSession(sessionId = sid, profile = profile.wireName)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort interrupt
        }
    }

    override suspend fun openStreamingStt(
        sampleRateHz: Int,
        onPartialTranscript: (String) -> Unit,
    ): StreamingSttSession? {
        return try {
            val ctx = requireActiveContext()
            val (client, req) = restClient.prepareAudioStreamSocket(
                serverId = ctx.host.serverId,
                endpoint = ctx.endpoint,
                path = "/api/audio/transcribe-stream",
                socketName = "transcribe-stream",
                profile = ctx.profile.wireName,
                allowInsecureLan = ctx.host.allowInsecureLan,
            )
            openHermesStreamingStt(
                client = client,
                request = req,
                sampleRateHz = sampleRateHz,
                onPartialTranscript = onPartialTranscript,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun openStreamingTts(
        onSpeakingStarted: () -> Unit,
        onOutputRms: (Float) -> Unit,
    ): StreamingTtsSession? {
        if (routeBadgeProvider() == WearAudioRouteBadge.CAPTIONS_ONLY) {
            return null
        }
        return try {
            val ctx = requireActiveContext()
            val (client, req) = restClient.prepareAudioStreamSocket(
                serverId = ctx.host.serverId,
                endpoint = ctx.endpoint,
                path = "/api/audio/speak-stream",
                socketName = "speak-stream",
                profile = ctx.profile.wireName,
                allowInsecureLan = ctx.host.allowInsecureLan,
            )
            openHermesStreamingTts(
                client = client,
                request = req,
                pcmPlayer = streamingPcmPlayer,
                onSpeakingStarted = onSpeakingStarted,
                onOutputRms = onOutputRms,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val LEASE_NAME = "diaktor:wear"
    }
}
