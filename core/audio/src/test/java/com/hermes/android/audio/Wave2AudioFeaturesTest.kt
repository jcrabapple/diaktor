package com.hermes.android.audio

import com.hermes.android.audio.chained.BargeInAction
import com.hermes.android.audio.chained.ChainedBargeInDetector
import com.hermes.android.audio.chained.SpokenApprovalDecision
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.isTtsSelfEcho
import com.hermes.android.audio.chained.parseSpokenApproval
import com.hermes.android.audio.chained.parseSpokenClarifyChoice
import com.hermes.android.audio.dictation.DictationDraftMerger
import com.hermes.android.audio.readaloud.ReadAloudDiskCache
import com.hermes.android.audio.readaloud.ReadAloudFocusMachine
import com.hermes.android.audio.readaloud.splitReadAloudChunks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Wave2AudioFeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `DictationDraftMerger preserves manual edits and restores draft on cancel`() {
        val merger = DictationDraftMerger()
        merger.begin("Check the logs")
        assertEquals("Check the logs for errors", merger.applyPartial("for errors"))

        // User edits manually -> partials must stop overwriting!
        merger.onUserDraftChanged("Check the logs for auth errors right now")
        assertTrue(merger.wasManuallyEdited)
        assertNull(merger.applyPartial("for errors in nginx"))
        assertNull(merger.finish("for errors in nginx"))

        // Clean cancel without manual edit restores original draft
        merger.begin("Prefix:")
        assertEquals("Prefix: testing", merger.applyPartial("testing"))
        assertEquals("Prefix:", merger.cancel())
    }

    @Test
    fun `ReadAloudFocusMachine handles transient loss, permanent loss, and user pause`() {
        val fm = ReadAloudFocusMachine()
        fm.onStartOrUserResume()
        assertTrue(fm.onTransientFocusLoss())
        assertTrue("Transient loss should auto-resume on regain", fm.onFocusRegained())

        // User pause during transient loss must NOT auto-resume!
        assertTrue(fm.onTransientFocusLoss())
        fm.onUserPause()
        assertFalse("User-paused playback must stay paused on regain", fm.onFocusRegained())

        // Permanent loss stays paused
        fm.onStartOrUserResume()
        fm.onPermanentFocusLoss()
        assertFalse(fm.onFocusRegained())
    }

    @Test
    fun `splitReadAloudChunks starts small, grows progressively, and preserves decimals`() {
        val prose = buildString {
            append("Version 3.14 is live on backup.sh right now. ")
            append("Here is the full summary of every server check that finished overnight. ")
            repeat(12) { idx ->
                append("Check number ${idx + 1} completed cleanly with zero warnings across all monitored services. ")
            }
        }
        val chunks = splitReadAloudChunks(prose, firstChunkTargetChars = 140, maxChunkChars = 600)
        assertTrue("Expected multiple progressive chunks, got ${chunks.size}", chunks.size >= 3)
        assertTrue("First chunk should be concise for fast first audio: ${chunks[0].length}", chunks[0].length <= 160)
        assertTrue("Second chunk should grow larger than first", chunks[1].length > chunks[0].length)
        assertTrue("Decimal 3.14 must stay intact", chunks[0].contains("3.14"))
        assertTrue("Filename backup.sh must stay intact", chunks[0].contains("backup.sh"))
    }

    @Test
    fun `ReadAloudDiskCache persists audio atomically and evicts LRU entries`() {
        var now = 10_000L
        val cache = ReadAloudDiskCache(
            cacheDir = tempFolder.newFolder("ra_cache"),
            maxEntries = 2,
            ttlMs = 60_000L,
            clockMs = { now },
        )
        cache.put("k1", SynthesizedAudio(byteArrayOf(1, 2, 3), "audio/mpeg"))
        now += 100L
        cache.put("k2", SynthesizedAudio(byteArrayOf(4, 5, 6), "audio/wav"))
        now += 100L
        // Touch k1 so k2 becomes least-recently-used
        val hit1 = cache.get("k1")
        assertNotNull(hit1)
        assertEquals("audio/mpeg", hit1!!.mimeType)
        now += 100L
        cache.put("k3", SynthesizedAudio(byteArrayOf(7, 8, 9), "audio/mpeg"))

        assertNotNull("Most recently used k1 must survive LRU eviction", cache.get("k1"))
        assertNotNull("Newest k3 must be cached", cache.get("k3"))
        assertNull("Oldest k2 should be evicted", cache.get("k2"))
    }

    @Test
    fun `ChainedBargeInDetector holds on sustained voice, resumes on false bump, and rejects TTS self-echo`() {
        val detector = ChainedBargeInDetector(
            graceFrames = 5,
            normalTriggerFrames = 4,
            settleFrames = 3,
            verifyWindowFrames = 6,
            maxFalseHolds = 2,
        )
        detector.resetForNewReply(initialAmbientFloor = 0.005f)
        // Learn quiet speaker bleed during grace frames
        repeat(5) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.02f)) }

        // Sustained loud sound triggers HOLD_PLAYBACK
        repeat(3) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.18f)) }
        assertEquals(BargeInAction.HOLD_PLAYBACK, detector.onPlaybackFrame(0.18f))
        assertTrue(detector.isHolding)

        // Quiet during settle + verify -> false hold resumes playback seamlessly!
        repeat(8) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.004f)) }
        assertEquals(BargeInAction.RESUME_FALSE_HOLD, detector.onPlaybackFrame(0.004f))
        assertFalse(detector.isHolding)

        // Second hold with sustained user speech confirms barge-in!
        repeat(3) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.20f)) }
        assertEquals(BargeInAction.HOLD_PLAYBACK, detector.onPlaybackFrame(0.20f))
        repeat(3) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.01f)) } // settle
        repeat(3) { assertEquals(BargeInAction.NONE, detector.onPlaybackFrame(0.15f)) } // user speaking
        assertEquals(BargeInAction.CONFIRM_USER_SPEECH, detector.onPlaybackFrame(0.15f))

        // Transcript echo rejection
        assertTrue(isTtsSelfEcho("the nightly backup finished cleanly", "Good news, the nightly backup finished cleanly at midnight."))
        assertFalse(isTtsSelfEcho("cancel the deploy right now", "Good news, the nightly backup finished cleanly at midnight."))
    }

    @Test
    fun `SpokenApprovalEngine safely parses approvals, rejects hedges, and picks clarify ordinals`() {
        assertEquals(SpokenApprovalDecision.ALLOW_ONCE, parseSpokenApproval("um, yes allow once"))
        assertEquals(SpokenApprovalDecision.ALLOW_ONCE, parseSpokenApproval("Go ahead."))
        assertEquals(SpokenApprovalDecision.DENY, parseSpokenApproval("No, deny"))

        // Hedges, questions, and uncertain phrases must stay AMBIGUOUS
        assertEquals(SpokenApprovalDecision.AMBIGUOUS, parseSpokenApproval("yes but check staging first"))
        assertEquals(SpokenApprovalDecision.AMBIGUOUS, parseSpokenApproval("can you run it"))
        assertEquals(SpokenApprovalDecision.AMBIGUOUS, parseSpokenApproval("no wait let me think"))
        assertEquals(SpokenApprovalDecision.AMBIGUOUS, parseSpokenApproval("I don't know what that does"))

        val choices = listOf("Deploy to staging", "Deploy to production", "Cancel")
        assertEquals("Deploy to production", parseSpokenClarifyChoice("the second one", choices))
        assertEquals("Cancel", parseSpokenClarifyChoice("last", choices))
        assertEquals("Deploy to staging", parseSpokenClarifyChoice("Deploy to staging", choices))
        assertNull("Non-selection containing a number must not match option 2", parseSpokenClarifyChoice("wait 2 minutes", choices))
    }
}
