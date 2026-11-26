package com.hermes.android.audio.wire

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Verified Google Gemini Live (`BidiGenerateContentConstrained`) wire protocol DTOs.
 *
 * Outbound messages follow `BidiGenerateContentClientMessage` (exactly one top-level field set:
 * `setup`, `realtimeInput`, `toolResponse`, or `clientContent`). Inbound messages follow
 * `BidiGenerateContentServerMessage` with lossless fallback for unknown future frames.
 */

@Serializable
data class GeminiLiveSessionResumptionConfig(
    val handle: String? = null,
)

@Serializable
data class GeminiLiveSetup(
    val model: String,
    val sessionResumption: GeminiLiveSessionResumptionConfig = GeminiLiveSessionResumptionConfig(),
)

@Serializable
data class GeminiLiveBlob(
    val mimeType: String,
    val data: String,
)

@Serializable
data class GeminiLiveRealtimeInput(
    val audio: GeminiLiveBlob? = null,
    val audioStreamEnd: Boolean? = null,
)

@Serializable
data class GeminiLiveFunctionResponse(
    val id: String,
    val name: String,
    val response: JsonObject,
)

@Serializable
data class GeminiLiveToolResponse(
    val functionResponses: List<GeminiLiveFunctionResponse>,
)

@Serializable
data class GeminiLiveTextPart(
    val text: String,
)

@Serializable
data class GeminiLiveContentTurn(
    val role: String = "user",
    val parts: List<GeminiLiveTextPart>,
)

@Serializable
data class GeminiLiveClientContent(
    val turns: List<GeminiLiveContentTurn>,
    val turnComplete: Boolean = true,
)

@Serializable
data class GeminiLiveClientMessage(
    val setup: GeminiLiveSetup? = null,
    val realtimeInput: GeminiLiveRealtimeInput? = null,
    val toolResponse: GeminiLiveToolResponse? = null,
    val clientContent: GeminiLiveClientContent? = null,
) {
    companion object {
        const val PCM_INPUT_MIME_TYPE = "audio/pcm;rate=16000"

        fun setup(model: String, resumptionHandle: String? = null): GeminiLiveClientMessage =
            GeminiLiveClientMessage(
                setup = GeminiLiveSetup(
                    model = model,
                    sessionResumption = GeminiLiveSessionResumptionConfig(
                        handle = resumptionHandle?.takeIf { it.isNotBlank() },
                    ),
                ),
            )

        fun audioChunk(base64Pcm16k: String, mimeType: String = PCM_INPUT_MIME_TYPE): GeminiLiveClientMessage =
            GeminiLiveClientMessage(
                realtimeInput = GeminiLiveRealtimeInput(
                    audio = GeminiLiveBlob(mimeType = mimeType, data = base64Pcm16k),
                ),
            )

        fun audioStreamEnd(): GeminiLiveClientMessage =
            GeminiLiveClientMessage(
                realtimeInput = GeminiLiveRealtimeInput(audioStreamEnd = true),
            )

        fun toolResponse(responses: List<GeminiLiveFunctionResponse>): GeminiLiveClientMessage =
            GeminiLiveClientMessage(
                toolResponse = GeminiLiveToolResponse(functionResponses = responses),
            )

        fun clientText(text: String, turnComplete: Boolean = true): GeminiLiveClientMessage =
            GeminiLiveClientMessage(
                clientContent = GeminiLiveClientContent(
                    turns = listOf(GeminiLiveContentTurn(role = "user", parts = listOf(GeminiLiveTextPart(text)))),
                    turnComplete = turnComplete,
                ),
            )
    }
}

// ── Inbound server messages ───────────────────────────────────────────────────────────────────

@Serializable
data class GeminiLivePart(
    val text: String? = null,
    val inlineData: GeminiLiveBlob? = null,
)

@Serializable
data class GeminiLiveModelTurn(
    val parts: List<GeminiLivePart> = emptyList(),
)

@Serializable
data class GeminiLiveTranscription(
    val text: String = "",
    val finished: Boolean? = null,
)

@Serializable
data class GeminiLiveServerContent(
    val modelTurn: GeminiLiveModelTurn? = null,
    val turnComplete: Boolean = false,
    val interrupted: Boolean = false,
    val generationComplete: Boolean = false,
    val inputTranscription: GeminiLiveTranscription? = null,
    val outputTranscription: GeminiLiveTranscription? = null,
)

@Serializable
data class GeminiLiveFunctionCall(
    val id: String = "",
    val name: String,
    val args: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class GeminiLiveToolCall(
    val functionCalls: List<GeminiLiveFunctionCall> = emptyList(),
)

@Serializable
data class GeminiLiveToolCallCancellation(
    val ids: List<String> = emptyList(),
)

@Serializable
data class GeminiLiveGoAway(
    val timeLeft: String? = null,
)

@Serializable
data class GeminiLiveSessionResumptionUpdate(
    val newHandle: String? = null,
    val resumable: Boolean? = null,
)

@Serializable
data class GeminiLiveServerMessage(
    val setupComplete: JsonObject? = null,
    val serverContent: GeminiLiveServerContent? = null,
    val toolCall: GeminiLiveToolCall? = null,
    val toolCallCancellation: GeminiLiveToolCallCancellation? = null,
    val goAway: GeminiLiveGoAway? = null,
    val sessionResumptionUpdate: GeminiLiveSessionResumptionUpdate? = null,
    val usageMetadata: JsonObject? = null,
)

sealed interface GeminiLiveEvent {
    data object SetupComplete : GeminiLiveEvent

    data class AudioOutput(
        val mimeType: String,
        val base64Data: String,
    ) : GeminiLiveEvent {
        override fun toString(): String = "AudioOutput(mimeType=$mimeType, base64Chars=${base64Data.length})"
    }

    data class TextOutput(val text: String) : GeminiLiveEvent

    data class InputTranscription(
        val text: String,
        val finished: Boolean,
    ) : GeminiLiveEvent

    data class OutputTranscription(
        val text: String,
        val finished: Boolean,
    ) : GeminiLiveEvent

    data class TurnComplete(val generationComplete: Boolean = false) : GeminiLiveEvent

    data object Interrupted : GeminiLiveEvent

    data class ToolCall(val calls: List<GeminiLiveFunctionCall>) : GeminiLiveEvent

    data class ToolCallCancellation(val ids: List<String>) : GeminiLiveEvent

    data class GoAway(val timeLeftSeconds: Double?) : GeminiLiveEvent

    data class SessionResumptionUpdate(
        val newHandle: String?,
        val resumable: Boolean,
    ) : GeminiLiveEvent {
        override fun toString(): String =
            "SessionResumptionUpdate(hasHandle=${!newHandle.isNullOrBlank()}, resumable=$resumable)"
    }

    data class Unknown(val rawFrameSummary: String) : GeminiLiveEvent
}

object GeminiLiveWireCodec {
    fun encodeClientMessage(message: GeminiLiveClientMessage): String =
        HermesJson.encodeToString(GeminiLiveClientMessage.serializer(), message)

    fun decodeServerEvents(rawJson: String): List<GeminiLiveEvent> {
        val parsed = try {
            HermesJson.decodeFromString(GeminiLiveServerMessage.serializer(), rawJson)
        } catch (e: Exception) {
            return listOf(GeminiLiveEvent.Unknown(SecretRedactor.redact(e.message ?: "unparseable frame")))
        }

        val events = mutableListOf<GeminiLiveEvent>()

        if (parsed.setupComplete != null) {
            events.add(GeminiLiveEvent.SetupComplete)
        }

        parsed.sessionResumptionUpdate?.let { update ->
            events.add(
                GeminiLiveEvent.SessionResumptionUpdate(
                    newHandle = update.newHandle?.takeIf { it.isNotBlank() },
                    resumable = update.resumable ?: !update.newHandle.isNullOrBlank(),
                )
            )
        }

        parsed.goAway?.let { goAway ->
            events.add(GeminiLiveEvent.GoAway(parseProtobufDurationSeconds(goAway.timeLeft)))
        }

        parsed.toolCallCancellation?.let { cancel ->
            if (cancel.ids.isNotEmpty()) {
                events.add(GeminiLiveEvent.ToolCallCancellation(cancel.ids))
            }
        }

        parsed.toolCall?.let { tc ->
            if (tc.functionCalls.isNotEmpty()) {
                events.add(GeminiLiveEvent.ToolCall(tc.functionCalls))
            }
        }

        parsed.serverContent?.let { content ->
            if (content.interrupted) {
                events.add(GeminiLiveEvent.Interrupted)
            }
            content.inputTranscription?.let { inTx ->
                if (inTx.text.isNotEmpty() || inTx.finished == true) {
                    events.add(
                        GeminiLiveEvent.InputTranscription(
                            text = inTx.text,
                            finished = inTx.finished == true,
                        )
                    )
                }
            }
            content.outputTranscription?.let { outTx ->
                if (outTx.text.isNotEmpty() || outTx.finished == true) {
                    events.add(
                        GeminiLiveEvent.OutputTranscription(
                            text = outTx.text,
                            finished = outTx.finished == true,
                        )
                    )
                }
            }
            content.modelTurn?.parts?.forEach { part ->
                part.inlineData?.let { blob ->
                    if (blob.data.isNotEmpty()) {
                        events.add(GeminiLiveEvent.AudioOutput(blob.mimeType, blob.data))
                    }
                }
                part.text?.takeIf { it.isNotEmpty() }?.let { txt ->
                    events.add(GeminiLiveEvent.TextOutput(txt))
                }
            }
            if (content.turnComplete) {
                events.add(GeminiLiveEvent.TurnComplete(generationComplete = content.generationComplete))
            }
        }

        if (events.isEmpty() && parsed.usageMetadata == null) {
            events.add(GeminiLiveEvent.Unknown("empty_or_unrecognized_server_message"))
        }

        return events
    }

    /**
     * Parses protobuf JSON duration strings like `"60s"`, `"12.5s"`, `"300.000s"` into seconds.
     */
    internal fun parseProtobufDurationSeconds(raw: String?): Double? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val numeric = if (cleaned.endsWith("s", ignoreCase = true)) {
            cleaned.dropLast(1)
        } else {
            cleaned
        }
        return numeric.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }
}
