package xyz.doikki.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusRecoveryPolicyTest {

    @Test
    fun `transient loss pauses and gain auto resumes`() {
        val policy = AudioFocusRecoveryPolicy()

        assertEquals(
            listOf(AudioFocusAction.PAUSE_FOR_TRANSIENT),
            policy.onFocusChange(AudioFocusEvent.LOSS_TRANSIENT, isPlaying = true)
        )
        assertFalse(policy.hasFocus())

        assertEquals(
            listOf(AudioFocusAction.RESUME, AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = false)
        )
        assertTrue(policy.hasFocus())
    }

    @Test
    fun `permanent loss does not auto resume on gain`() {
        val policy = AudioFocusRecoveryPolicy()

        assertEquals(
            listOf(AudioFocusAction.PAUSE),
            policy.onFocusChange(AudioFocusEvent.LOSS, isPlaying = true)
        )
        assertFalse(policy.hasFocus())

        assertEquals(
            listOf(AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = false)
        )
    }

    @Test
    fun `manual pause is not resumed after transient loss`() {
        val policy = AudioFocusRecoveryPolicy()

        assertTrue(policy.onFocusChange(AudioFocusEvent.LOSS_TRANSIENT, isPlaying = false).isEmpty())
        assertEquals(
            listOf(AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = false)
        )
    }

    @Test
    fun `denied focus request starts playback when focus arrives later`() {
        val policy = AudioFocusRecoveryPolicy()

        assertTrue(policy.needsRequest())
        assertFalse(policy.onFocusRequestResult(granted = false))
        assertTrue(policy.needsRequest())

        assertEquals(
            listOf(AudioFocusAction.RESUME, AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = false)
        )
    }

    @Test
    fun `granted focus request is not requested twice`() {
        val policy = AudioFocusRecoveryPolicy()

        assertTrue(policy.onFocusRequestResult(granted = true))
        assertFalse(policy.needsRequest())
        assertTrue(policy.hasFocus())
    }

    @Test
    fun `ducking restores volume without resuming`() {
        val policy = AudioFocusRecoveryPolicy()

        assertEquals(
            listOf(AudioFocusAction.DUCK),
            policy.onFocusChange(AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK, isPlaying = true)
        )
        assertEquals(
            listOf(AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = true)
        )
    }

    @Test
    fun `abandon clears pending resume state`() {
        val policy = AudioFocusRecoveryPolicy()
        policy.onFocusChange(AudioFocusEvent.LOSS_TRANSIENT, isPlaying = true)

        policy.abandon()

        assertFalse(policy.hasFocus())
        assertTrue(policy.needsRequest())
        assertEquals(
            listOf(AudioFocusAction.RESTORE_VOLUME),
            policy.onFocusChange(AudioFocusEvent.GAIN, isPlaying = false)
        )
    }
}
