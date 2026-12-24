package me.lingci.lib.compose.fileselect

import android.content.Context
import androidx.compose.material3.ColorScheme

/**
 * 文件选择页主题注入点。
 *
 * lib-compose 是基础库，不能反向依赖宿主（dy-player / dm-tool）的主题实现；
 * 而 [FileSelectorActivity] 是独立 Activity，宿主的 Compose 主题（如 DyLikeTheme）不跨 Activity 生效。
 * 因此宿主可在 Application.onCreate 里设置 [provider]，按自己的应用内主题设置返回对应的
 * ColorScheme；未设置或返回 null 时跟随系统深浅色并使用 Material3 默认配色。
 *
 * provider 在每次打开文件选择页时调用，传入 applicationContext，返回 null 表示回退默认行为。
 */
object FilePickerTheme {
    @Volatile
    var provider: ((Context) -> ColorScheme?)? = null
}