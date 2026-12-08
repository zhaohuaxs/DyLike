package me.lingci.dy.player.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundPlayStateMachineTest {

    private val machine = BackgroundPlayStateMachine()

    @Test
    fun `pause skips pausing when background play is pending`() {
        val context = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            hasPlayer = true,
            isActivePlayback = true,
        )

        assertEquals(
            listOf(BackgroundPlayAction.SKIP_PAUSE),
            machine.onEvent(BackgroundPlayEvent.PAUSE, context)
        )
    }

    @Test
    fun `pause still pauses for manual pause or configuration change`() {
        val manualPause = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            hasPlayer = true,
            isActivePlayback = false,
        )
        assertEquals(
            listOf(BackgroundPlayAction.PAUSE_AND_SAVE),
            machine.onEvent(BackgroundPlayEvent.PAUSE, manualPause)
        )

        val rotating = manualPause.copy(
            isChangingConfigurations = true,
            isActivePlayback = true,
        )
        assertEquals(
            listOf(BackgroundPlayAction.PAUSE_AND_SAVE),
            machine.onEvent(BackgroundPlayEvent.PAUSE, rotating)
        )
    }

    @Test
    fun `pause skips in pip`() {
        val context = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            isInPictureInPictureMode = true,
            hasPlayer = true,
            isActivePlayback = true,
        )

        assertEquals(
            listOf(BackgroundPlayAction.SKIP_PAUSE),
            machine.onEvent(BackgroundPlayEvent.PAUSE, context)
        )
    }

    @Test
    fun `stop enters background only with active playback`() {
        val active = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            hasPlayer = true,
            isActivePlayback = true,
        )
        assertEquals(
            listOf(BackgroundPlayAction.ENTER_BACKGROUND),
            machine.onEvent(BackgroundPlayEvent.STOP, active)
        )

        val paused = active.copy(isActivePlayback = false)
        assertEquals(
            listOf(BackgroundPlayAction.NONE),
            machine.onEvent(BackgroundPlayEvent.STOP, paused)
        )
    }

    @Test
    fun `stop closes bound session when playback is no longer active`() {
        val context = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            hasPlayer = false,
            isActivePlayback = false,
            isBoundToService = true,
        )

        assertEquals(
            listOf(BackgroundPlayAction.CLOSE_SESSION),
            machine.onEvent(BackgroundPlayEvent.STOP, context)
        )
    }

    @Test
    fun `stop ignores user exit configuration change and pip`() {
        val base = BackgroundPlayContext(
            backgroundPlayEnabled = true,
            hasPlayer = true,
            isActivePlayback = true,
        )

        assertEquals(
            listOf(BackgroundPlayAction.NONE),
            machine.onEvent(BackgroundPlayEvent.STOP, base.copy(isUserInitiatedExit = true))
        )
        assertEquals(
            listOf(BackgroundPlayAction.NONE),
            machine.onEvent(BackgroundPlayEvent.STOP, base.copy(isChangingConfigurations = true))
        )
        assertEquals(
            listOf(BackgroundPlayAction.NONE),
            machine.onEvent(BackgroundPlayEvent.STOP, base.copy(isInPictureInPictureMode = true))
        )
    }

    @Test
    fun `start reclaims player when service still holds it`() {
        val context = BackgroundPlayContext(serviceHoldingPlayer = true, hasPlayer = false)

        assertEquals(
            listOf(BackgroundPlayAction.RECLAIM_PLAYER),
            machine.onEvent(BackgroundPlayEvent.START, context)
        )
    }

    @Test
    fun `start restarts when view lost its player`() {
        val context = BackgroundPlayContext(
            isBoundToService = true,
            hasPlayer = false,
        )

        assertEquals(
            listOf(BackgroundPlayAction.RESTART_PLAYBACK),
            machine.onEvent(BackgroundPlayEvent.START, context)
        )

        assertEquals(
            listOf(BackgroundPlayAction.RESTART_PLAYBACK),
            machine.onEvent(
                BackgroundPlayEvent.START,
                BackgroundPlayContext(needsRestartOnForeground = true)
            )
        )
    }

    @Test
    fun `start binds for reclaim after activity recreation`() {
        val context = BackgroundPlayContext(
            pendingBgReclaim = true,
            isBoundToService = false,
            hasPlayer = false,
        )

        assertEquals(
            listOf(BackgroundPlayAction.BIND_FOR_RECLAIM),
            machine.onEvent(BackgroundPlayEvent.START, context)
        )
    }

    @Test
    fun `pip exit pauses only when background play is disabled`() {
        assertEquals(
            listOf(BackgroundPlayAction.PAUSE_ON_PIP_EXIT),
            machine.onEvent(
                BackgroundPlayEvent.PIP_EXIT,
                BackgroundPlayContext(backgroundPlayEnabled = false, hasPlayer = true)
            )
        )
        assertEquals(
            listOf(BackgroundPlayAction.DEFER_TO_ON_STOP),
            machine.onEvent(
                BackgroundPlayEvent.PIP_EXIT,
                BackgroundPlayContext(backgroundPlayEnabled = true, hasPlayer = true)
            )
        )
    }

    @Test
    fun `notification skip keeps service only in background`() {
        assertEquals(
            listOf(BackgroundPlayAction.KEEP_SERVICE),
            machine.onEvent(
                BackgroundPlayEvent.NOTIFICATION_SKIP,
                BackgroundPlayContext(isForeground = false)
            )
        )
        assertEquals(
            listOf(BackgroundPlayAction.STOP_SERVICE),
            machine.onEvent(
                BackgroundPlayEvent.NOTIFICATION_SKIP,
                BackgroundPlayContext(isForeground = true)
            )
        )
    }
}
