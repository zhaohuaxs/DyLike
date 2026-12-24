package me.lingci.lib.compose.fileselect

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import me.lingci.lib.base.util.FileOperator
import me.lingci.lib.base.util.JsonUtil
import me.lingci.lib.base.util.SpBase

/**
 * Compose 版文件选择器，独立于 lib-base 的旧页面，供各 app 模块复用。
 *
 * 对外 API（启动方法 / 返回 Key）与旧版保持一致：调用方只需替换 import 即可迁移。
 */
class FileSelectorActivity : ComponentActivity() {

    companion object {
        const val KEY_PATH = "path"
        const val KEY_FOLDER = "folder"

        private const val KEY_MULTI_MODE = "multiMode"
        private const val KEY_FILE_TYPE = "fileType"
        private const val KEY_FOLDER_MODE = "folderMode"
        private const val KEY_FOLDER_MULTI_MODE = "folderMultiMode"

        fun Intent.selectorFile(): List<String> =
            getStringArrayListExtra(KEY_PATH) ?: emptyList()

        fun Intent.selectorFile(onSelect: (paths: List<String>, folderMode: Boolean) -> Unit) {
            onSelect(selectorFile(), getBooleanExtra(KEY_FOLDER, false))
        }

        fun start(context: Activity, launcher: ActivityResultLauncher<Intent>) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, true)
                    putExtra(KEY_FOLDER_MODE, false)
                }
            )
        }

        fun start(
            context: Activity,
            fileType: ArrayList<String>,
            launcher: ActivityResultLauncher<Intent>,
        ) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, true)
                    putExtra(KEY_FOLDER_MODE, false)
                    putStringArrayListExtra(KEY_FILE_TYPE, fileType)
                }
            )
        }

        fun startSingle(context: Activity, launcher: ActivityResultLauncher<Intent>) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, false)
                    putExtra(KEY_FOLDER_MODE, false)
                }
            )
        }

        fun startSingle(
            context: Activity,
            fileType: ArrayList<String>,
            launcher: ActivityResultLauncher<Intent>,
        ) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, false)
                    putExtra(KEY_FOLDER_MODE, false)
                    putStringArrayListExtra(KEY_FILE_TYPE, fileType)
                }
            )
        }

        fun startFolder(context: Activity, launcher: ActivityResultLauncher<Intent>) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, false)
                    putExtra(KEY_FOLDER_MODE, true)
                }
            )
        }

        /** 多目录勾选：可勾选多个目录，返回勾选列表。 */
        fun startFolders(context: Activity, launcher: ActivityResultLauncher<Intent>) {
            launcher.launch(
                Intent(context, FileSelectorActivity::class.java).apply {
                    putExtra(KEY_MULTI_MODE, true)
                    putExtra(KEY_FOLDER_MODE, true)
                    putExtra(KEY_FOLDER_MULTI_MODE, true)
                }
            )
        }
    }

    private class SpFavorites(context: Context) : FavoriteFoldersStore {
        private val sp = SpBase(context.applicationContext)

        override fun load(): List<String> =
            sp.useFolders?.let { JsonUtil.toList<String>(it) } ?: emptyList()

        override fun save(paths: List<String>) {
            sp.useFolders = JsonUtil.toJsonString(paths)
        }
    }

    /** 由 Route 注入，统一处理系统返回键与顶部返回按钮：逐级回退，到 root 后关闭。 */
    private var onBackAction: (() -> Unit)? = null

    // 固定字体缩放：列表行高是固定值，系统放大字体会撑破布局。与旧版行为一致。
    override fun attachBaseContext(newBase: Context) {
        val configuration = newBase.resources.configuration
        configuration.fontScale = 1f
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    override fun getResources(): Resources {
        val resources = super.getResources()
        val configuration = resources.configuration
        return if (configuration.fontScale != 1f) {
            configuration.fontScale = 1f
            baseContext.createConfigurationContext(configuration).resources
        } else {
            resources
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val multiMode = intent.getBooleanExtra(KEY_MULTI_MODE, true)
        val folderMode = intent.getBooleanExtra(KEY_FOLDER_MODE, false)
        val folderMultiMode = intent.getBooleanExtra(KEY_FOLDER_MULTI_MODE, false)
        val extensions = intent.getStringArrayListExtra(KEY_FILE_TYPE)
            ?.toList() ?: FileOperator.XML_EXTENSIONS.toList()
        val mode = when {
            folderMode && folderMultiMode -> PickerMode.MultiFolder
            folderMode -> PickerMode.SingleFolder
            multiMode -> PickerMode.MultiFile
            else -> PickerMode.SingleFile
        }
        val store = SpFavorites(this)

        setContent {
            val context = LocalContext.current
            val systemDark = isSystemInDarkTheme()
            // 宿主注入的方案优先（dy-player 的三态主题/品牌色/动态取色、dm-tool 的跟随系统主题）；
            // 未注入或返回 null 时跟随系统深浅色，使用 Material3 默认配色。
            val colorScheme = remember(systemDark) {
                FilePickerTheme.provider?.invoke(context.applicationContext)
            } ?: if (systemDark) darkColorScheme() else lightColorScheme()
            val dark = colorScheme.background.luminance() < 0.5f
            val view = LocalView.current
            SideEffect {
                applySystemBarAppearance(window, view, colorScheme, dark)
            }
            MaterialTheme(colorScheme = colorScheme) {
                val vm: FilePickerViewModel = viewModel(
                    factory = remember {
                        viewModelFactory {
                            initializer { FilePickerViewModel(mode, extensions, store) }
                        }
                    }
                )
                val back: () -> Unit = {
                    if (!vm.onBack()) finish()
                }
                onBackAction = back
                FilePickerRoute(
                    viewModel = vm,
                    onFinish = { paths, folder -> finishWith(paths, folder) },
                    onCancel = { finish() },
                    onBack = back,
                )
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                onBackAction?.invoke() ?: finish()
            }
        })
    }

    /**
     * 该 Activity 不走 edge-to-edge：按当前配色同步系统栏底色与图标明暗。
     * 否则在「应用内主题与系统深浅不一致」时会残留系统主题对应的旧系统栏配色。
     * 状态栏底色与 TopAppBar 容器色（MaterialTheme.colorScheme.surface）保持一致，
     * 避免状态栏与工具栏之间出现色差接缝；导航栏贴内容区底部，沿用页面背景色。
     */
    @Suppress("DEPRECATION")
    private fun applySystemBarAppearance(
        window: Window,
        view: View,
        colorScheme: ColorScheme,
        dark: Boolean,
    ) {
        window.statusBarColor = colorScheme.surface.toArgb()
        window.navigationBarColor = colorScheme.background.toArgb()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    private fun finishWith(paths: List<String>, folderMode: Boolean) {
        val result = Intent().apply {
            putStringArrayListExtra(KEY_PATH, ArrayList(paths))
            putExtra(KEY_FOLDER, folderMode)
        }
        setResult(RESULT_OK, result)
        finish()
    }
}
