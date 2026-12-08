package me.lingci.dy.player.playback

/** 后台播放/Lifecycle 事件。 */
enum class BackgroundPlayEvent {
    PAUSE,
    STOP,
    START,
    PIP_EXIT,
    NOTIFICATION_SKIP,
}

/** 状态机输出的动作，由 Activity/Service 执行。 */
enum class BackgroundPlayAction {
    SKIP_PAUSE,
    PAUSE_AND_SAVE,
    ENTER_BACKGROUND,
    CLOSE_SESSION,
    RECLAIM_PLAYER,
    RESTART_PLAYBACK,
    BIND_FOR_RECLAIM,
    PAUSE_ON_PIP_EXIT,
    DEFER_TO_ON_STOP,
    KEEP_SERVICE,
    STOP_SERVICE,
    NONE,
}

/** 一次决策所需的快照，避免状态机直接依赖 Activity/VideoView。 */
data class BackgroundPlayContext(
    val backgroundPlayEnabled: Boolean = false,
    val isForeground: Boolean = false,
    val isChangingConfigurations: Boolean = false,
    val isUserInitiatedExit: Boolean = false,
    val isInPictureInPictureMode: Boolean = false,
    val hasPlayer: Boolean = false,
    val isActivePlayback: Boolean = false,
    val isBoundToService: Boolean = false,
    val serviceHoldingPlayer: Boolean = false,
    val needsRestartOnForeground: Boolean = false,
    val pendingBgReclaim: Boolean = false,
) {
    val shouldEnterBackground: Boolean
        get() = backgroundPlayEnabled && hasPlayer && isActivePlayback
}

/**
 * 后台播放状态机：把 onPause/onStop/onStart/PiP/通知动作的决策收拢为纯逻辑。
 *
 * 覆盖历史修复：
 * - onPause 不抢在 onStop 前暂停；
 * - onStop 进入后台交接；
 * - onStart 取回/重建/等待 Service；
 * - PiP 退出不主动后台；
 * - 通知 PREV/NEXT 在 Service 持有 player 时保留同一 Service。
 */
class BackgroundPlayStateMachine {

    fun onEvent(event: BackgroundPlayEvent, context: BackgroundPlayContext): List<BackgroundPlayAction> {
        return when (event) {
            BackgroundPlayEvent.PAUSE -> onPause(context)
            BackgroundPlayEvent.STOP -> onStop(context)
            BackgroundPlayEvent.START -> onStart(context)
            BackgroundPlayEvent.PIP_EXIT -> onPipExit(context)
            BackgroundPlayEvent.NOTIFICATION_SKIP -> onNotificationSkip(context)
        }
    }

    private fun onPause(context: BackgroundPlayContext): List<BackgroundPlayAction> {
        if (context.isInPictureInPictureMode) return listOf(BackgroundPlayAction.SKIP_PAUSE)
        if (!context.isChangingConfigurations &&
            !context.isUserInitiatedExit &&
            context.shouldEnterBackground
        ) {
            return listOf(BackgroundPlayAction.SKIP_PAUSE)
        }
        return listOf(BackgroundPlayAction.PAUSE_AND_SAVE)
    }

    private fun onStop(context: BackgroundPlayContext): List<BackgroundPlayAction> {
        if (context.isUserInitiatedExit) return listOf(BackgroundPlayAction.NONE)
        if (context.isChangingConfigurations) return listOf(BackgroundPlayAction.NONE)
        if (context.isInPictureInPictureMode) return listOf(BackgroundPlayAction.NONE)
        return when {
            context.shouldEnterBackground -> listOf(BackgroundPlayAction.ENTER_BACKGROUND)
            context.isBoundToService -> listOf(BackgroundPlayAction.CLOSE_SESSION)
            else -> listOf(BackgroundPlayAction.NONE)
        }
    }

    private fun onStart(context: BackgroundPlayContext): List<BackgroundPlayAction> {
        return when {
            context.serviceHoldingPlayer -> listOf(BackgroundPlayAction.RECLAIM_PLAYER)
            context.needsRestartOnForeground || (context.isBoundToService && !context.hasPlayer) ->
                listOf(BackgroundPlayAction.RESTART_PLAYBACK)
            context.pendingBgReclaim && !context.isBoundToService && !context.hasPlayer ->
                listOf(BackgroundPlayAction.BIND_FOR_RECLAIM)
            else -> listOf(BackgroundPlayAction.NONE)
        }
    }

    private fun onPipExit(context: BackgroundPlayContext): List<BackgroundPlayAction> {
        return if (!context.backgroundPlayEnabled) {
            if (context.hasPlayer) listOf(BackgroundPlayAction.PAUSE_ON_PIP_EXIT)
            else listOf(BackgroundPlayAction.NONE)
        } else {
            listOf(BackgroundPlayAction.DEFER_TO_ON_STOP)
        }
    }

    private fun onNotificationSkip(context: BackgroundPlayContext): List<BackgroundPlayAction> {
        return if (context.isForeground) {
            listOf(BackgroundPlayAction.STOP_SERVICE)
        } else {
            listOf(BackgroundPlayAction.KEEP_SERVICE)
        }
    }
}
