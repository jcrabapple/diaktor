package com.hermes.android.audio.chained

import java.util.Locale

enum class BargeInAction {
    NONE,
    HOLD_PLAYBACK,
    CONFIRM_USER_SPEECH,
    RESUME_FALSE_HOLD,
}

/**
 * Non-destructive hold-and-verify barge-in detector for chained voice playback:
 * 1. Learns the 80th-percentile speaker bleed during the opening `graceFrames` (500ms) of playback.
 * 2. Requires sustained energy above `max(floor * 2.8, bleed80 * 1.65)` (300ms normally, 500ms over loud bleed)
 *    before requesting `HOLD_PLAYBACK` (pausing playback rather than flushing it).
 * 3. During hold verification, waits `settleFrames` (300ms) and checks if the user continues speaking
 *    within `verifyWindowFrames` (900ms). If silent -> `RESUME_FALSE_HOLD` seamlessly!
 * 4. Caps false holds at `maxFalseHolds` (2) per reply so loud rooms never repeatedly stutter playback.
 */
class ChainedBargeInDetector(
    private val graceFrames: Int = 25, // 500ms @ 20ms/frame
    private val normalTriggerFrames: Int = 15, // 300ms
    private val loudBleedTriggerFrames: Int = 25, // 500ms
    private val settleFrames: Int = 15, // 300ms
    private val verifyWindowFrames: Int = 45, // 900ms
    private val loudBleedThreshold: Float = 0.06f,
    private val maxFalseHolds: Int = 2,
) {
    private var playbackFrames = 0
    private val bleedSamples = ArrayList<Float>(graceFrames)
    private var learnedBleed80 = 0.02f
    private var ambientFloor = 0.008f
    private var aboveThresholdStreak = 0
    private var falseHoldCount = 0

    private var holding = false
    private var holdFrames = 0
    private var holdVoiceFrames = 0

    val isHolding: Boolean get() = holding
    val falseHoldsExhausted: Boolean get() = falseHoldCount >= maxFalseHolds

    fun resetForNewReply(initialAmbientFloor: Float = 0.008f) {
        playbackFrames = 0
        bleedSamples.clear()
        learnedBleed80 = 0.02f
        ambientFloor = initialAmbientFloor.coerceIn(0.002f, 0.04f)
        aboveThresholdStreak = 0
        falseHoldCount = 0
        holding = false
        holdFrames = 0
        holdVoiceFrames = 0
    }

    fun onPlaybackFrame(rms: Float): BargeInAction {
        if (falseHoldCount >= maxFalseHolds) return BargeInAction.NONE

        if (holding) {
            holdFrames++
            if (holdFrames <= settleFrames) {
                // Allow speaker reverberation to decay before sampling true user voice.
                return BargeInAction.NONE
            }
            val voiceThreshold = maxOf(0.024f, ambientFloor * 2.5f)
            if (rms >= voiceThreshold) {
                holdVoiceFrames++
                if (holdVoiceFrames >= 4) {
                    holding = false
                    return BargeInAction.CONFIRM_USER_SPEECH
                }
            }
            if (holdFrames >= settleFrames + verifyWindowFrames) {
                holding = false
                holdFrames = 0
                holdVoiceFrames = 0
                falseHoldCount++
                aboveThresholdStreak = 0
                return BargeInAction.RESUME_FALSE_HOLD
            }
            return BargeInAction.NONE
        }

        playbackFrames++
        if (playbackFrames <= graceFrames) {
            bleedSamples.add(rms)
            if (playbackFrames == graceFrames) {
                val sorted = bleedSamples.sorted()
                val idx80 = ((sorted.size - 1) * 0.80f).toInt().coerceIn(0, sorted.lastIndex)
                learnedBleed80 = maxOf(0.018f, sorted[idx80])
            }
            return BargeInAction.NONE
        }

        val triggerThreshold = maxOf(0.045f, ambientFloor * 2.8f, learnedBleed80 * 1.65f)
        val requiredFrames = if (learnedBleed80 >= loudBleedThreshold) {
            loudBleedTriggerFrames
        } else {
            normalTriggerFrames
        }

        if (rms >= triggerThreshold) {
            aboveThresholdStreak++
            if (aboveThresholdStreak >= requiredFrames) {
                holding = true
                holdFrames = 0
                holdVoiceFrames = 0
                aboveThresholdStreak = 0
                return BargeInAction.HOLD_PLAYBACK
            }
        } else {
            aboveThresholdStreak = (aboveThresholdStreak - 1).coerceAtLeast(0)
        }
        return BargeInAction.NONE
    }
}

private val ECHO_PUNCT_RE = Regex("""[^\p{L}\p{N}\s]""")
private val ECHO_WS_RE = Regex("""\s+""")

/**
 * Sliding-window transcript echo filter: returns `true` when [heardTranscript] closely matches
 * a contiguous slice of [spokenAssistantText] (similarity >= 0.60), catching speaker bleed that
 * slipped past hardware AEC while letting genuine user barge-ins pass.
 */
fun isTtsSelfEcho(
    heardTranscript: String,
    spokenAssistantText: String,
    threshold: Double = 0.60,
): Boolean {
    val heard = normalizeForEcho(heardTranscript)
    val spoken = normalizeForEcho(spokenAssistantText)
    if (heard.length < 4 || spoken.length < 4) return false
    if (spoken.contains(heard)) return true

    val heardTokens = heard.split(' ').filter { it.isNotEmpty() }
    val spokenTokens = spoken.split(' ').filter { it.isNotEmpty() }
    if (heardTokens.isEmpty() || spokenTokens.isEmpty()) return false

    // Direct word-level sliding window overlap
    val windowSize = heardTokens.size.coerceAtMost(spokenTokens.size)
    var bestRatio = 0.0
    for (start in 0..(spokenTokens.size - windowSize)) {
        val slice = spokenTokens.subList(start, start + windowSize).joinToString(" ")
        val ratio = bigramDiceSimilarity(heard, slice)
        if (ratio >= threshold) return true
        if (ratio > bestRatio) bestRatio = ratio
    }
    return bestRatio >= threshold
}

private fun normalizeForEcho(input: String): String =
    ECHO_PUNCT_RE.replace(input.lowercase(Locale.US), " ")
        .replace(ECHO_WS_RE, " ")
        .trim()

private fun bigramDiceSimilarity(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.length < 2 || b.length < 2) return 0.0
    val counts = HashMap<String, Int>()
    for (i in 0 until a.length - 1) {
        val bg = a.substring(i, i + 2)
        counts[bg] = (counts[bg] ?: 0) + 1
    }
    var matches = 0
    for (i in 0 until b.length - 1) {
        val bg = b.substring(i, i + 2)
        val c = counts[bg] ?: 0
        if (c > 0) {
            matches++
            counts[bg] = c - 1
        }
    }
    return (2.0 * matches) / ((a.length - 1) + (b.length - 1))
}
