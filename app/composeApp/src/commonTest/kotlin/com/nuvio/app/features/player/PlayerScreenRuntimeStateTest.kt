package com.nuvio.app.features.player

import com.nuvio.app.features.localvideo.LOCAL_VIDEO_TYPE
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PlayerScreenRuntimeStateTest {

    @Test
    fun folderVideosKeepTheirPlayerSettingsWithoutReportingWatchHistory() {
        val args = testPlayerScreenArgs().copy(
            sourceUrl = "content://provider/tree/films/document/7",
            videoId = null,
            contentType = LOCAL_VIDEO_TYPE,
            parentMetaType = LOCAL_VIDEO_TYPE,
            parentMetaId = "local-key",
        )
        val runtime = PlayerScreenRuntime(args)
        assertTrue(runtime.isLocalVideo)
        assertFalse(runtime.shouldTrackWatchProgress)
        assertNull(runtime.playbackSession.lastSourceUrl)
        assertEquals("local-key", runtime.playbackSession.videoId)
        assertFalse(runtime.isLiveTvPlayback)
        assertTrue(PlayerScreenRuntime(testPlayerScreenArgs()).shouldTrackWatchProgress)
    }

    @Test
    fun controlsStartHidden() {
        assertFalse(PlayerScreenRuntime(testPlayerScreenArgs()).controlsVisible)
    }

    @Test
    fun subtitleAppearanceUpdatesWithoutAPlaybackSnapshot() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val visibleStyle = derivedStateOf { runtime.subtitleStyle }
        assertEquals(SubtitleAppearance(), visibleStyle.value.appearance)
        val style = runtime.subtitleStyle.copy(appearance = SubtitleAppearance(fontId = "serif", shadowEnabled = true))
        runtime.playerSettingsUiState = runtime.playerSettingsUiState.copy(subtitleStyle = style)
        assertEquals(style, visibleStyle.value)
    }

    @Test
    fun endedSnapshotRetainsDurationOnlyForTheSamePlayback() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(durationMs = 30_000L))
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isEnded = true))
        assertEquals(30_000L, runtime.playbackSnapshot.durationMs)
        assertFalse(runtime.isAtNextEpisodeThreshold())

        runtime.activeSourceUrl = "https://example.com/another.mp4"
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot())
        assertEquals(0L, runtime.playbackSnapshot.durationMs)

        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(durationMs = 121_000L))
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isEnded = true))
        assertTrue(runtime.isAtNextEpisodeThreshold())
    }

    @Test
    fun shortErrorClipsDoNotStartOrCompleteScrobbling() = runTest {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply { scope = backgroundScope }
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(
            isLoading = false, isPlaying = true, positionMs = 29_000L, durationMs = 30_000L,
        ))
        runtime.emitTrackingScrobbleStart()
        assertFalse(runtime.hasRequestedScrobbleStartForCurrentItem)
        runtime.emitStopScrobbleForCurrentProgress()
        assertFalse(runtime.hasSentCompletionScrobbleForCurrentItem)

        runtime.hasRequestedScrobbleStartForCurrentItem = true
        runtime.scrobbleStartRequestGeneration = 1L
        runtime.emitTrackingScrobblePause()
        runtime.emitTrackingScrobbleStop()
        assertEquals(1L, runtime.scrobbleStartRequestGeneration)
    }

    @Test
    fun bufferedScrubKeepsReleasedPositionUntilThePlayerAcknowledgesIt() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val buffering = PlayerPlaybackSnapshot(isLoading = true, positionMs = 30_000L, durationMs = 120_000L)
        runtime.playbackSnapshot = buffering
        runtime.isScrubbingTimeline = true
        runtime.scrubbingPositionMs = 80_000L

        runtime.finishTimelineScrub(80_000L)
        assertFalse(runtime.isScrubbingTimeline)
        assertEquals(80_000L, runtime.scrubbingPositionMs)
        runtime.updatePlaybackSnapshot(buffering)
        assertEquals(80_000L, runtime.scrubbingPositionMs)
        runtime.updatePlaybackSnapshot(buffering.copy(positionMs = 30_250L))
        assertEquals(80_000L, runtime.scrubbingPositionMs)

        runtime.updatePlaybackSnapshot(buffering.copy(positionMs = 80_000L))
        assertNull(runtime.scrubbingPositionMs)
        assertEquals(80_000L, runtime.playbackSnapshot.positionMs)
    }

    @Test
    fun backwardScrubAlsoKeepsTheTargetDuringBuffering() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val buffering = PlayerPlaybackSnapshot(isLoading = true, positionMs = 90_000L, durationMs = 120_000L)
        runtime.playbackSnapshot = buffering

        runtime.finishTimelineScrub(20_000L)
        runtime.updatePlaybackSnapshot(buffering)
        assertEquals(20_000L, runtime.scrubbingPositionMs)

        runtime.updatePlaybackSnapshot(buffering.copy(positionMs = 20_100L))
        assertNull(runtime.scrubbingPositionMs)
    }

    @Test
    fun bufferingEndReleasesThePreviewEvenWhenThePlayerLandsOnAnotherKeyframe() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = true, positionMs = 30_000L)
        runtime.finishTimelineScrub(80_000L)

        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, positionMs = 78_000L))

        assertNull(runtime.scrubbingPositionMs)
        assertEquals(78_000L, runtime.playbackSnapshot.positionMs)
    }

    @Test
    fun activePlaybackKeepsItsExistingScrubReleaseBehavior() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, positionMs = 30_000L)
        runtime.isScrubbingTimeline = true
        runtime.scrubbingPositionMs = 80_000L

        runtime.finishTimelineScrub(80_000L)

        assertFalse(runtime.isScrubbingTimeline)
        assertNull(runtime.scrubbingPositionMs)
        assertEquals(30_000L to 80_000L, runtime.lastManualSkipSeekPositions)
    }

    @Test
    fun oldSeekUpdatesDoNotOverrideANewerScrub() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = true, positionMs = 30_000L)
        runtime.finishTimelineScrub(80_000L)
        runtime.isScrubbingTimeline = true
        runtime.scrubbingPositionMs = 100_000L

        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, positionMs = 80_000L))

        assertTrue(runtime.isScrubbingTimeline)
        assertEquals(100_000L, runtime.scrubbingPositionMs)
    }

    @Test
    fun tappingNextEpisodeDuringSearchKeepsTheCurrentJob() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val job = Job()
        runtime.nextEpisodeAutoPlayJob = job
        runtime.nextEpisodeAutoPlaySearching = true

        runtime.playNextEpisode()

        assertSame(job, runtime.nextEpisodeAutoPlayJob)
        assertTrue(job.isActive)
        job.cancel()
    }

    @Test
    fun tappingNextEpisodeDuringCountdownKeepsTheCurrentJob() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val job = Job()
        runtime.nextEpisodeAutoPlayJob = job
        runtime.nextEpisodeAutoPlayCountdown = 2

        runtime.playNextEpisode()

        assertSame(job, runtime.nextEpisodeAutoPlayJob)
        assertTrue(job.isActive)
        job.cancel()
    }

    @Test
    fun parentalGuideDoesNotRevealPlaybackControls() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.parentalWarnings = listOf(ParentalWarning(label = "Violence", severity = "Mild"))

        runtime.tryShowParentalGuide()

        assertTrue(runtime.showParentalGuide)
        assertFalse(runtime.controlsVisible)
    }

    @Test
    fun sourceFilterUpdatesInvalidateUiWithoutPlaybackUpdates() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val selectedFilter = derivedStateOf { runtime.sourceStreamsState.selectedFilter }

        assertNull(selectedFilter.value)

        runtime.sourceStreamsState = StreamsUiState(selectedFilter = "addon-id")

        assertEquals("addon-id", selectedFilter.value)
    }

    @Test
    fun episodeFilterUpdatesInvalidateUiWithoutPlaybackUpdates() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        val selectedFilter = derivedStateOf { runtime.episodeStreamsRepoState.selectedFilter }

        assertNull(selectedFilter.value)

        runtime.episodeStreamsRepoState = StreamsUiState(selectedFilter = "addon-id")

        assertEquals("addon-id", selectedFilter.value)
    }

    @Test
    fun restoredLaunchResumesFromTheCurrentPosition() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs().copy(initialPositionMs = 351_000L))

        assertEquals(351_000L, runtime.currentLaunch(testPlayerLaunch()).initialPositionMs)

        runtime.initialSeekApplied = true
        runtime.updatePlaybackSnapshot(
            PlayerPlaybackSnapshot(isPlaying = true, positionMs = 442_000L, durationMs = 1_200_000L),
        )

        assertEquals(442_000L, runtime.currentLaunch(testPlayerLaunch()).initialPositionMs)
    }

    @Test
    fun restoredLaunchFollowsTheActiveEpisode() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs())
        runtime.updatePlaybackSnapshot(
            PlayerPlaybackSnapshot(isPlaying = true, positionMs = 442_000L, durationMs = 1_200_000L),
        )
        runtime.activeSourceUrl = "https://example.com/episode-2.mp4"
        runtime.activeVideoId = "tt1234567:1:2"
        runtime.activeSeasonNumber = 1
        runtime.activeEpisodeNumber = 2
        runtime.activeInitialPositionMs = 60_000L

        val launch = runtime.currentLaunch(testPlayerLaunch())

        assertEquals("https://example.com/episode-2.mp4", launch.sourceUrl)
        assertEquals("tt1234567:1:2", launch.videoId)
        assertEquals(1, launch.seasonNumber)
        assertEquals(2, launch.episodeNumber)
        assertEquals(60_000L, launch.initialPositionMs)
    }

    @Test
    fun seekScrobbleUpdate_requiresActiveIncompletePlayback() {
        assertTrue(
            shouldUpdateTrackingScrobbleAfterSeek(
                hasActiveScrobble = true,
                progressPercent = 50f,
            ),
        )
        assertFalse(
            shouldUpdateTrackingScrobbleAfterSeek(
                hasActiveScrobble = false,
                progressPercent = 50f,
            ),
        )
        assertFalse(
            shouldUpdateTrackingScrobbleAfterSeek(
                hasActiveScrobble = true,
                progressPercent = 80f,
            ),
        )
    }

    @Test
    fun stopScrobble_closesActiveSessionBelowOnePercent() {
        assertTrue(
            shouldSendStopScrobble(
                hasActiveScrobble = true,
                progressPercent = 0f,
            ),
        )
        assertTrue(
            shouldSendStopScrobble(
                hasActiveScrobble = true,
                progressPercent = 0.5f,
            ),
        )
    }

    @Test
    fun stopScrobble_skipsEarlyProgressWithoutActiveSession() {
        assertFalse(
            shouldSendStopScrobble(
                hasActiveScrobble = false,
                progressPercent = 0.5f,
            ),
        )
        assertFalse(
            shouldSendStopScrobble(
                hasActiveScrobble = false,
                progressPercent = 79.99f,
            ),
        )
    }

    @Test
    fun stopScrobble_allowsCompletionWithoutActiveSession() {
        assertTrue(
            shouldSendStopScrobble(
                hasActiveScrobble = false,
                progressPercent = 80f,
            ),
        )
        assertTrue(
            shouldSendStopScrobble(
                hasActiveScrobble = false,
                progressPercent = 100f,
            ),
        )
    }

    @Test
    fun runtimeCarriesSubtitleRequestExtrasFromItsLaunch() {
        val extras = SubtitleRequestExtras(filename = "Movie.2024.mkv", videoSize = 42L)
        assertEquals(extras, PlayerScreenRuntime(testPlayerScreenArgs(subtitleExtras = extras)).activeSubtitleExtras)
        assertNull(PlayerScreenRuntime(testPlayerScreenArgs()).activeSubtitleExtras)
    }

    @Test
    fun activeSubtitleExtrasIsMutableForHashEnrichment() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(
            subtitleExtras = SubtitleRequestExtras(filename = "Movie.mkv", videoSize = 500L),
        ))
        assertEquals("Movie.mkv", runtime.activeSubtitleExtras?.filename)
        assertNull(runtime.activeSubtitleExtras?.videoHash)

        // Simulate hash computation enrichment (as done by onExtrasUpdated callback).
        val enriched = runtime.activeSubtitleExtras!!.copy(videoHash = "0011223344556677")
        runtime.activeSubtitleExtras = enriched

        assertEquals("0011223344556677", runtime.activeSubtitleExtras?.videoHash)
        assertEquals("Movie.mkv", runtime.activeSubtitleExtras?.filename)
        assertEquals(500L, runtime.activeSubtitleExtras?.videoSize)
    }

    @Test
    fun activeSubtitleExtrasCanBeResetToNull() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(
            subtitleExtras = SubtitleRequestExtras(filename = "Movie.mkv", videoHash = "abc"),
        ))
        assertEquals("abc", runtime.activeSubtitleExtras?.videoHash)

        // Simulate switching to a downloaded episode (no stream extras).
        runtime.activeSubtitleExtras = null
        assertNull(runtime.activeSubtitleExtras)
    }

    @Test
    fun activeSubtitleExtrasCanBeReplacedWithNewStreamExtras() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(
            subtitleExtras = SubtitleRequestExtras(filename = "OldFile.mkv", videoHash = "oldhash", videoSize = 100L),
        ))

        // Simulate switching to a new source with different behavior hints.
        val newExtras = SubtitleRequestExtras(filename = "NewFile.mkv", videoSize = 999L)
        runtime.activeSubtitleExtras = newExtras

        assertEquals("NewFile.mkv", runtime.activeSubtitleExtras?.filename)
        assertEquals(999L, runtime.activeSubtitleExtras?.videoSize)
        assertNull(runtime.activeSubtitleExtras?.videoHash, "Old hash must not carry over")
    }

    @Test
    fun skipAndDoubleTapChainFromThePendingTargetDuringBuffering() = runTest {
        val controller = SeekRecorder()
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
            scope = backgroundScope
            playerController = controller
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 600_000L)
        }
        runtime.seekBy(10_000L)
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = true, positionMs = 0L))
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Forward)
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Backward)
        runtime.seekBy(-10_000L)
        assertEquals(listOf(610_000L, 620_000L, 610_000L, 600_000L), controller.targets)
    }

    @Test
    fun confirmedSkipReturnsToThePlaybackClock() = runTest {
        val controller = SeekRecorder()
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
            scope = backgroundScope
            playerController = controller
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 100_000L)
        }
        runtime.seekBy(10_000L)
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, positionMs = 110_250L))
        assertNull(runtime.pendingSeekTarget)
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Backward)
        assertEquals(listOf(110_000L, 100_250L), controller.targets)
    }

    @Test
    fun doubleTapsUseConfiguredStepsAndClampAtBothEnds() = runTest {
        val controller = SeekRecorder()
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
            scope = backgroundScope
            playerController = controller
            playerSettingsUiState = playerSettingsUiState.copy(skipForwardSeconds = 15, skipBackwardSeconds = 5)
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 3_000L, durationMs = 28_000L)
        }
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Backward)
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Forward)
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Forward)
        assertEquals(listOf(0L, 15_000L, 28_000L), controller.targets)
        assertEquals(30_000L, runtime.accumulatedSeekState?.amountMs)
    }

    @Test
    fun unavailableSeekNeverSendsACommandOrPublishesAPendingTime() = runTest {
        val controller = SeekRecorder(canSeek = false)
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
            scope = backgroundScope
            playerController = controller
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 90_000L)
        }
        runtime.seekBy(-10_000L)
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Forward)
        assertTrue(controller.targets.isEmpty())
        assertNull(runtime.pendingSeekTarget)
        assertNull(runtime.lastManualSkipSeekPositions)
        assertNull(runtime.seekProgressSyncJob)
        assertTrue(runtime.gestureFeedback?.messageRes != null)
    }

    @Test
    fun loadingWithNoClockCannotTurnARewindIntoARestart() = runTest {
        val controller = SeekRecorder()
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
            scope = backgroundScope
            playerController = controller
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = true, positionMs = 0L)
        }
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Backward)
        runtime.seekBy(10_000L)
        assertTrue(controller.targets.isEmpty())
        runtime.finishTimelineScrub(90_000L)
        runtime.seekBy(-10_000L)
        assertEquals(listOf(80_000L), controller.targets)
    }

    private fun streamRuntime(canSeek: Boolean = true) = PlayerScreenRuntime(testPlayerScreenArgs()).apply {
        playerController = SeekRecorder(canSeek, AndroidPlaybackEngine.ExoPlayer)
        playerSettingsUiState = playerSettingsUiState.copy(
            androidPlaybackEngine = AndroidPlaybackEngine.ExoPlayer,
            autoSwitchPlaybackEngineOnError = true,
            privateViewingEnabled = true,
        )
        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 600_000L, durationMs = 7_200_000L)
    }

    @Test
    fun timelineRetryUsesTheSelectedTimeWhenTheEngineCannotSeek() = runTest {
        val runtime = streamRuntime(canSeek = false).apply { scope = backgroundScope }
        assertNull(runtime.manualSeekController(900_000L))
        assertTrue(runtime.showSwitchEngineConfirm)
        assertNull(runtime.playbackEngineOverride)
        assertEquals(900_000L, runtime.retrySeekPositionMs)
        runtime.switchPlaybackEngine(runtime.retrySeekPositionMs)
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
        assertEquals(900_000L, runtime.activeInitialPositionMs)
    }

    @Test
    fun skipThatActuallyRestartsUsesTheRequestedTimeOnTheAlternateEngine() = runTest {
        val runtime = streamRuntime().apply { scope = backgroundScope }
        runtime.handleDoubleTapSeek(PlayerSeekDirection.Forward)
        val key = runtime.activePlaybackKey
        val zero = PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, positionMs = 0L)
        assertFalse(runtime.updatePlaybackSnapshot(zero))
        assertEquals(600_000L, runtime.playbackSnapshot.positionMs)
        runtime.streamSeekCheck!!.firstZero = TimeSource.Monotonic.markNow() - 300.milliseconds
        assertFalse(runtime.updatePlaybackSnapshot(zero.copy(positionMs = 350L)))
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
        assertEquals(610_000L, runtime.activeInitialPositionMs)
        assertFalse(runtime.updatePlaybackSnapshot(zero, key))
        assertNull(runtime.streamSeekCheck)
    }

    @Test
    fun transientZeroAndIntentionalRewindDoNotChangeEngines() = runTest {
        val runtime = streamRuntime().apply { scope = backgroundScope }
        runtime.seekBy(-10_000L)
        val zero = PlayerPlaybackSnapshot(isLoading = false, positionMs = 0L)
        runtime.updatePlaybackSnapshot(zero.copy(isLoading = true))
        assertNull(runtime.streamSeekCheck!!.firstZero)
        runtime.updatePlaybackSnapshot(zero)
        runtime.updatePlaybackSnapshot(zero.copy(positionMs = 590_000L))
        assertNull(runtime.streamSeekCheck?.firstZero)
        runtime.manualSeekController(0L)?.seekTo(0L)
        assertTrue(runtime.updatePlaybackSnapshot(zero))
        assertNull(runtime.streamSeekCheck)
        assertNull(runtime.playbackEngineOverride)
        assertFalse(runtime.showSwitchEngineConfirm)
    }

    @Test
    fun disabledAutomaticSwitchOffersRetryAndANewSourceDiscardsTheCheck() = runTest {
        val runtime = streamRuntime().apply {
            scope = backgroundScope
            playerSettingsUiState = playerSettingsUiState.copy(autoSwitchPlaybackEngineOnError = false)
        }
        runtime.seekBy(10_000L)
        val zero = PlayerPlaybackSnapshot(isLoading = false, positionMs = 0L)
        runtime.streamSeekCheck!!.firstZero = TimeSource.Monotonic.markNow() - 300.milliseconds
        runtime.updatePlaybackSnapshot(zero)
        assertTrue(runtime.showSwitchEngineConfirm)
        assertEquals(610_000L, runtime.retrySeekPositionMs)
        assertNull(runtime.playbackEngineOverride)

        val next = streamRuntime().apply { scope = backgroundScope }
        next.seekBy(-10_000L)
        next.activeSourceUrl = "https://example.com/next.mp4"
        assertTrue(next.updatePlaybackSnapshot(zero))
        assertNull(next.streamSeekCheck)
        assertNull(next.playbackEngineOverride)
    }

    private fun autoRuntime(seekability: Boolean?, initialPositionMs: Long = 0L): PlayerScreenRuntime =
        PlayerScreenRuntime(testPlayerScreenArgs().copy(initialPositionMs = initialPositionMs)).apply {
            playerSettingsUiState = playerSettingsUiState.copy(
                androidPlaybackEngine = AndroidPlaybackEngine.Auto,
                autoSwitchPlaybackEngineOnError = false,
                privateViewingEnabled = true,
            )
            resetIdentityStateIfNeeded()
            playerControllerSourceUrl = activeSourceUrl
            playerController = SeekRecorder(
                canSeek = seekability != false,
                playbackEngine = AndroidPlaybackEngine.ExoPlayer,
                autoSeekability = seekability,
            )
        }

    @Test
    fun autoSwitchesAnUnseekableReadyFileBeforeAnySkip() = runTest {
        val runtime = autoRuntime(false).apply { scope = backgroundScope }
        val key = runtime.activePlaybackKey
        val ready = PlayerPlaybackSnapshot(isLoading = false, positionMs = 200L, durationMs = 7_200_000L)
        assertFalse(runtime.updatePlaybackSnapshot(ready, key))
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
        assertEquals(200L, runtime.activeInitialPositionMs)
        assertTrue(runtime.engineFailoverTriggered)
        assertFalse(runtime.updatePlaybackSnapshot(ready, key))
        assertFalse(runtime.maybeFailoverPlaybackEngine(AndroidPlaybackEngine.Libmpv))
    }

    @Test
    fun autoKeepsExoPlayerForSeekableOrUnknownMediaAndWaitsForReadiness() = runTest {
        val ready = PlayerPlaybackSnapshot(isLoading = false, durationMs = 7_200_000L)
        for (support in listOf(true, null)) {
            val runtime = autoRuntime(support).apply { scope = backgroundScope }
            assertTrue(runtime.updatePlaybackSnapshot(ready))
            assertNull(runtime.playbackEngineOverride)
        }
        val runtime = autoRuntime(false).apply { scope = backgroundScope }
        assertTrue(runtime.updatePlaybackSnapshot(ready.copy(isLoading = true)))
        assertNull(runtime.playbackEngineOverride)
        assertFalse(runtime.updatePlaybackSnapshot(ready))
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
    }

    @Test
    fun autoKeepsSavedResumeOffsetAndPausedStateWhenExoCannotSeek() = runTest {
        val runtime = autoRuntime(false, initialPositionMs = 900_000L).apply {
            scope = backgroundScope
            shouldPlay = false
            initialSeekApplied = true // Exo accepted the request during prepare.
        }
        assertFalse(runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false)))
        runtime.resetIdentityStateIfNeeded()
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
        assertEquals(900_000L, runtime.activeInitialPositionMs)
        assertFalse(runtime.initialSeekApplied)
        assertFalse(runtime.shouldPlay)
    }

    @Test
    fun autoKeepsSavedResumeFractionAndRecognizesEachNewSource() = runTest {
        val runtime = autoRuntime(false).apply {
            scope = backgroundScope
            activeInitialProgressFraction = 0.25f
            initialSeekApplied = false
        }
        val ready = PlayerPlaybackSnapshot(isLoading = false, durationMs = 1_000_000L)
        assertFalse(runtime.updatePlaybackSnapshot(ready))
        assertEquals(0.25f, runtime.activeInitialProgressFraction)
        runtime.activeSourceUrl = "https://example.com/another.mp4"
        runtime.resetIdentityStateIfNeeded()
        runtime.playerControllerSourceUrl = runtime.activeSourceUrl
        runtime.playerController = SeekRecorder(
            playbackEngine = AndroidPlaybackEngine.ExoPlayer,
            autoSeekability = true,
        )
        assertTrue(runtime.updatePlaybackSnapshot(ready))
        assertNull(runtime.playbackEngineOverride)
        assertFalse(runtime.engineFailoverTriggered)
    }

    @Test
    fun autoDoesNotSwitchLiveCastStaleOrExplicitEngineSessions() = runTest {
        val ready = PlayerPlaybackSnapshot(isLoading = false, durationMs = 7_200_000L)
        val explicit = autoRuntime(false).apply {
            scope = backgroundScope
            playerSettingsUiState = playerSettingsUiState.copy(androidPlaybackEngine = AndroidPlaybackEngine.ExoPlayer)
        }
        assertTrue(explicit.updatePlaybackSnapshot(ready))
        assertNull(explicit.playbackEngineOverride)
        val cast = autoRuntime(false).apply { scope = backgroundScope }
        assertTrue(cast.updatePlaybackSnapshot(ready.copy(castDeviceName = "TV")))
        assertNull(cast.playbackEngineOverride)
        val stale = autoRuntime(false).apply {
            scope = backgroundScope
            playerControllerSourceUrl = "https://example.com/previous.mp4"
        }
        assertTrue(stale.updatePlaybackSnapshot(ready))
        assertNull(stale.playbackEngineOverride)
        val live = autoRuntime(false).apply {
            scope = backgroundScope
            args = args.copy(contentType = "live", parentMetaType = "live")
        }
        assertTrue(live.updatePlaybackSnapshot(ready))
        assertNull(live.playbackEngineOverride)
    }

    @Test
    fun autoRetriesTheTargetWhenASeekableTimelineStillRestarts() = runTest {
        val runtime = autoRuntime(true).apply {
            scope = backgroundScope
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 600_000L, durationMs = 7_200_000L)
            initialLoadCompleted = true
        }
        runtime.seekBy(10_000L)
        val zero = PlayerPlaybackSnapshot(isLoading = false, positionMs = 0L, durationMs = 7_200_000L)
        assertFalse(runtime.updatePlaybackSnapshot(zero))
        runtime.streamSeekCheck!!.firstZero = TimeSource.Monotonic.markNow() - 300.milliseconds
        assertFalse(runtime.updatePlaybackSnapshot(zero))
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
        assertEquals(610_000L, runtime.activeInitialPositionMs)
    }

    @Test
    fun localFilesParticipateInAutoSelection() = runTest {
        val runtime = autoRuntime(false).apply {
            scope = backgroundScope
            args = args.copy(contentType = LOCAL_VIDEO_TYPE, parentMetaType = LOCAL_VIDEO_TYPE)
        }
        assertFalse(runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false)))
        assertEquals(AndroidPlaybackEngine.Libmpv, runtime.playbackEngineOverride)
    }

    @Test
    fun autoDoesNotOverrideAManualEngineSwitch() = runTest {
        val runtime = autoRuntime(false).apply {
            scope = backgroundScope
            engineFailoverDisarmed = true
        }
        assertTrue(runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false)))
        assertNull(runtime.playbackEngineOverride)
    }

    private class SeekRecorder(
        override val canSeek: Boolean = true,
        override val playbackEngine: AndroidPlaybackEngine? = null,
        override val autoSeekability: Boolean? = null,
    ) : PlayerEngineController {
        val targets = mutableListOf<Long>()
        override fun seekTo(positionMs: Long) { targets += positionMs }
        override fun seekBy(offsetMs: Long) = error("The engine must receive the computed target")
        override fun play() = Unit
        override fun pause() = Unit
        override fun retry() = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun getAudioTracks() = emptyList<AudioTrack>()
        override fun getSubtitleTracks() = emptyList<SubtitleTrack>()
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun selectSubtitleTrack(index: Int) = Unit
        override fun setSubtitleUri(url: String) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
    }

    private fun testPlayerScreenArgs(subtitleExtras: SubtitleRequestExtras? = null) = PlayerScreenArgs(
        profileId = 1,
        title = "Title",
        sourceUrl = "https://example.com/video.mp4",
        sourceAudioUrl = null,
        sourceHeaders = emptyMap(),
        sourceResponseHeaders = emptyMap(),
        streamType = null,
        providerName = "Provider",
        streamTitle = "Source",
        streamSubtitle = null,
        initialBingeGroup = null,
        pauseDescription = null,
        onBack = {},
        onOpenInExternalPlayer = null,
        onOpenExternalUrl = null,
        modifier = Modifier,
        logo = null,
        poster = null,
        background = null,
        seasonNumber = null,
        episodeNumber = null,
        episodeTitle = null,
        episodeThumbnail = null,
        contentType = "movie",
        videoId = "tt1234567",
        parentMetaId = "tt1234567",
        parentMetaType = "movie",
        providerAddonId = null,
        torrentInfoHash = null,
        torrentFileIdx = null,
        torrentFilename = null,
        torrentTrackers = emptyList(),
        initialPositionMs = 0L,
        initialProgressFraction = null,
        subtitleExtras = subtitleExtras,
    )

    private fun testPlayerLaunch() = PlayerLaunch(
        profileId = 1,
        title = "Title",
        sourceUrl = "https://example.com/video.mp4",
        streamTitle = "Source",
        providerName = "Provider",
        contentType = "movie",
        videoId = "tt1234567",
        parentMetaId = "tt1234567",
        parentMetaType = "movie",
    )
}
