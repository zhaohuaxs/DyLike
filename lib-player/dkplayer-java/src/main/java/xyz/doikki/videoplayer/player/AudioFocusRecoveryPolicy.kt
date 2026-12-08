package xyz.doikki.videoplayer.player

import android.media.AudioManager

/** 音频焦点事件，与 Android AudioManager 常量解耦，便于纯 JVM 测试。 */
enum class AudioFocusEvent {
    GAIN,
    GAIN_TRANSIENT,
    LOSS,
    LOSS_TRANSIENT,
    LOSS_TRANSIENT_CAN_DUCK;

    companion object {
        @JvmStatic
        fun fromAndroid(focusChange: Int): AudioFocusEvent? = when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> GAIN
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> GAIN_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS -> LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> LOSS_TRANSIENT_CAN_DUCK
            else -> null
        }
    }
}

/** 策略输出的动作，由 AudioFocusHelper 负责执行。 */
enum class AudioFocusAction {
    RESUME,
    PAUSE,
    PAUSE_FOR_TRANSIENT,
    DUCK,
    RESTORE_VOLUME,
}

/**
 * 音频焦点恢复策略：只维护状态并给出动作，不直接操作播放器。
 *
 * 规则：
 * - LOSS_TRANSIENT 暂停，GAIN 时自动续播；
 * - LOSS 永久丢失只暂停，GAIN 时由用户手动恢复；
 * - 用户手动暂停后遇到焦点变化，不自动续播；
 * - 请求焦点被拒绝时记录 startRequested，延迟获批后自动起播。
 */
class AudioFocusRecoveryPolicy {

    private var focused = false
    private var startRequested = false
    private var pausedForLoss = false

    /** 是否需要向系统请求焦点。 */
    fun needsRequest(): Boolean = !(focused && !pausedForLoss)

    /** 请求结果回填；返回当前是否已真正持有焦点。 */
    fun onFocusRequestResult(granted: Boolean): Boolean {
        if (granted) {
            focused = true
            pausedForLoss = false
            startRequested = false
            return true
        }
        startRequested = true
        return false
    }

    fun onFocusChange(event: AudioFocusEvent, isPlaying: Boolean): List<AudioFocusAction> {
        return when (event) {
            AudioFocusEvent.GAIN,
            AudioFocusEvent.GAIN_TRANSIENT -> {
                focused = true
                val actions = mutableListOf<AudioFocusAction>()
                if (startRequested || pausedForLoss) {
                    actions += AudioFocusAction.RESUME
                    startRequested = false
                    pausedForLoss = false
                }
                actions += AudioFocusAction.RESTORE_VOLUME
                actions
            }

            AudioFocusEvent.LOSS -> {
                focused = false
                pausedForLoss = false
                if (isPlaying) listOf(AudioFocusAction.PAUSE) else emptyList()
            }

            AudioFocusEvent.LOSS_TRANSIENT -> {
                focused = false
                if (isPlaying) {
                    pausedForLoss = true
                    listOf(AudioFocusAction.PAUSE_FOR_TRANSIENT)
                } else {
                    emptyList()
                }
            }

            AudioFocusEvent.LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPlaying) listOf(AudioFocusAction.DUCK) else emptyList()
            }
        }
    }

    fun hasFocus(): Boolean = focused

    fun abandon() {
        focused = false
        startRequested = false
        pausedForLoss = false
    }
}
