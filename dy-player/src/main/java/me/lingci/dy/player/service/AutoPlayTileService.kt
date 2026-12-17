package me.lingci.dy.player.service

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import me.lingci.dy.player.util.AppShortcuts

/**
 * 通知中心快捷设置磁贴：「自动播放」。
 *
 * 点按后以一次性 action 拉起首页并立即触发自动播放，不依赖也不修改
 * 实验室里的「App启动自动播放」开关，正常启动行为不受影响。
 * 磁贴是一次性动作而非开关，状态始终保持 INACTIVE。
 */
class AutoPlayTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = AppShortcuts.launchIntent(this, AppShortcuts.ACTION_AUTO_PLAY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ 只能通过 PendingIntent 启动 Activity，直接传 Intent 会抛异常
            val pendingIntent = PendingIntent.getActivity(
                this,
                AppShortcuts.ACTION_AUTO_PLAY.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
