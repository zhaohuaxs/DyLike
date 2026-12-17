package me.lingci.dy.player.util

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import android.os.Build
import me.lingci.dy.player.R
import me.lingci.dy.player.ui.compose.MainComposeActivity

/**
 * 快捷入口（通知中心快捷设置磁贴 + 桌面应用图标长按快捷方式）。
 *
 * 两个入口都只给 [MainComposeActivity] 传一次性 action：
 * - [ACTION_AUTO_PLAY]：单次触发自动播放（忽略「App启动自动播放」开关，不写回设置）
 * - [ACTION_HISTORY]：直接打开播放历史页
 *
 * 桌面快捷方式走动态注册（由 [publishDynamicShortcuts] 在 App 启动时写入），
 * 这样 intent 的包名随构建 flavor 的 applicationId 变化，不依赖静态 shortcuts.xml。
 */
object AppShortcuts {

    const val ACTION_AUTO_PLAY = "me.lingci.dy.player.action.SHORTCUT_AUTO_PLAY"
    const val ACTION_HISTORY = "me.lingci.dy.player.action.SHORTCUT_HISTORY"

    private const val SHORTCUT_ID_AUTO_PLAY = "shortcut_auto_play"
    private const val SHORTCUT_ID_HISTORY = "shortcut_history"

    /**
     * 桌面/磁贴启动首页的 intent。
     * 带上 CLEAR_TOP + SINGLE_TOP，让已存在的首页实例收到 onNewIntent 并回到前台。
     */
    fun launchIntent(context: Context, action: String): Intent =
        Intent(context, MainComposeActivity::class.java)
            .setAction(action)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )

    /**
     * 注册长按桌面图标可见的两个快捷方式。
     *
     * 已存在时不重复写入，避免触发系统对动态快捷方式更新频率的限制；
     * 低于 API 25 没有桌面快捷方式能力，直接跳过。
     */
    fun publishDynamicShortcuts(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val existingIds = ShortcutManagerCompat
            .getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC)
            .map { it.id }
            .toSet()
        if (existingIds.contains(SHORTCUT_ID_AUTO_PLAY) &&
            existingIds.contains(SHORTCUT_ID_HISTORY)
        ) return

        val autoPlay = ShortcutInfoCompat.Builder(context, SHORTCUT_ID_AUTO_PLAY)
            .setShortLabel(context.getString(R.string.shortcut_auto_play_short))
            .setLongLabel(context.getString(R.string.shortcut_auto_play_long))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_auto_play))
            .setIntent(launchIntent(context, ACTION_AUTO_PLAY))
            .build()

        val history = ShortcutInfoCompat.Builder(context, SHORTCUT_ID_HISTORY)
            .setShortLabel(context.getString(R.string.shortcut_history_short))
            .setLongLabel(context.getString(R.string.shortcut_history_long))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_history))
            .setIntent(launchIntent(context, ACTION_HISTORY))
            .build()

        ShortcutManagerCompat.setDynamicShortcuts(context, listOf(autoPlay, history))
    }
}
