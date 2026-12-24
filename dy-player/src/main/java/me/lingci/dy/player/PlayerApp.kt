package me.lingci.dy.player

import android.app.Application
import android.content.Context
import com.tencent.bugly.crashreport.CrashReport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.lingci.dy.player.cache.ProgressManagerImpl
import me.lingci.dy.player.migrate.MigrationChecker
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import me.lingci.dy.player.ui.compose.theme.dyLikeStandaloneScheme
import me.lingci.dy.player.util.PlayingListStore
import me.lingci.dy.player.util.SpUtil
import me.lingci.lib.base.crash.AppExceptionHandler
import me.lingci.lib.base.util.Log
import me.lingci.lib.compose.fileselect.FilePickerTheme
import me.lingci.lib.dm.view.util.XmlConverter
import me.lingci.lib.dm.view.util.XmlParseMode
import me.lingci.lib.player.exo.CustomExoMediaPlayerFactory
import xyz.doikki.videoplayer.player.VideoViewConfig
import xyz.doikki.videoplayer.player.VideoViewManager

/**
 * @author : happyc
 * time    : 2020/06/28
 * desc    :
 * version : 1.0
 */
internal class PlayerApp : Application() {

    companion object {

        private const val TAG = "PlayerApp"

        private var appContext: Context? = null

        fun getAppContext(): Context {
            return appContext!!
        }

        // 应用级协程作用域：与进程同生命周期，起播时异步写播放队列也用它
        internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // 启动迁移检查结果（§5.1）：首页 Activity 启动时等待此结果决定是否跳迁移页
        private val migrationNeeded = CompletableDeferred<Boolean>()

        /** 等待启动迁移检查完成；返回 true 表示存在旧版数据待迁移 */
        suspend fun awaitMigrationNeeded(): Boolean = migrationNeeded.await()

    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        initFilePickerTheme()
        initXmlParser()
        initDkPlayer()
        initCrash()
        migrateLegacyNeuralSuperResolution()
        publishShortcuts()
        checkMigration()
    }

    /**
     * 文件选择页（lib-compose 的独立 Activity）跟随应用内主题：
     * 每次打开时读取三态模式 / 品牌色 / 动态取色，构造与 DyLikeTheme 相同的配色。
     * 放 Application 而不是 Composable：进程重建后可能直接恢复到文件选择页，此时宿主 Compose 树尚未创建。
     */
    private fun initFilePickerTheme() {
        FilePickerTheme.provider = { context ->
            val sp = SpUtil(context)
            val mode = ThemeMode.entries.getOrElse(sp.themeMode) { ThemeMode.System }
            val brand = BrandHue.entries.getOrElse(sp.brandHue) { BrandHue.Purple }
            dyLikeStandaloneScheme(context, mode, brand, sp.dynamicColor)
        }
    }

    /** 注册桌面图标长按快捷方式（自动播放 / 播放历史） */
    private fun publishShortcuts() {
        try {
            me.lingci.dy.player.util.AppShortcuts.publishDynamicShortcuts(this)
        } catch (e: Exception) {
            Log.d(TAG, "publishDynamicShortcuts failed: ${e.message}", e)
        }
    }

    /** NCNN 超分已移除：把旧开关的一次性迁移放在启动最前面，后续读取只看 SGSR1 开关。 */
    private fun migrateLegacyNeuralSuperResolution() {
        try {
            SpUtil(this).migrateLegacyNeuralSuperResolution()
        } catch (e: Exception) {
            Log.d(TAG, "migrateLegacyNeuralSuperResolution failed: ${e.message}", e)
        }
    }

    /** 启动时检查 SP → Room 迁移状态：全新安装直接落 app_meta 标记，旧数据通知首页跳迁移页 */
    private fun checkMigration() {
        appScope.launch {
            try {
                val needed = MigrationChecker.check(SpUtil(this@PlayerApp))
                migrationNeeded.complete(needed)
            } catch (e: Exception) {
                // 检查失败按"无需迁移"处理，避免卡死启动流程（实验室入口仍可手动触发）
                Log.d(TAG, "checkMigration failed: ${e.message}", e)
                migrationNeeded.complete(false)
            }
            // 与迁移检查顺序执行：两者都会首次触发 DatabaseManager 建连，
            // 并发时可能各自 build 一个 RoomDatabase 实例。顺带清理异常退出残留的会话。
            try {
                PlayingListStore.cleanup()
            } catch (e: Exception) {
                Log.d(TAG, "cleanupPlayingListSessions failed: ${e.message}", e)
            }
        }
    }

    private fun initXmlParser() {
        XmlConverter.parseMode = if (SpUtil(this).dmXmlLenient) {
            XmlParseMode.LENIENT
        } else {
            XmlParseMode.STRICT
        }
    }

    private fun initDkPlayer() {
        VideoViewManager.setConfig(
            VideoViewConfig.newBuilder()
                // Global default is only a safe fallback for views without explicit core injection.
                // dy-player playback screens override each CustomVideoView via DyPlayerCoreRegistry.
                .setPlayerFactory(CustomExoMediaPlayerFactory.create())
                //.setRenderViewFactory(SurfaceRenderViewFactory.create())
                .setProgressManager(ProgressManagerImpl())
                .setLogEnabled(BuildConfig.DEBUG)
                .build()
        )
    }

    private fun initCrash() {
        val buglyAppId = BuildConfig.BUGLY_APP_ID
        if (buglyAppId.isNotEmpty()) {
            CrashReport.initCrashReport(applicationContext, buglyAppId, false)
        }
        Thread.setDefaultUncaughtExceptionHandler(AppExceptionHandler(this))
    }

}
