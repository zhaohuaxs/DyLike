package me.lingci.dy.player.ui.compose.short_video

import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.awaitCancellation

/**
 * Compose Dialog 会创建独立 Window，默认不会继承短视频页的沉浸标志。
 * 这里找到当前 Dialog 的 Window，隐藏状态栏/导航栏并关闭 decor fits。
 *
 * 先等一帧再查找 Window：组合阶段视图树可能还没 attach，过早查找会拿不到 Dialog Window。
 * 输入法弹出或窗口重新获得焦点时系统栏也可能闪回，因此在焦点恢复时再隐藏一次。
 */
@Composable
internal fun ImmersiveDialogEffect() {
    val view = LocalView.current
    LaunchedEffect(view) {
        withFrameNanos { }
        val dialogWindow = view.findDialogWindow() ?: return@LaunchedEffect

        fun hideSystemBars() {
            WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
            dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        hideSystemBars()
        dialogWindow.decorView.post { hideSystemBars() }

        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) hideSystemBars()
        }
        dialogWindow.decorView.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        try {
            awaitCancellation()
        } finally {
            dialogWindow.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
}

private fun View.findDialogWindow(): android.view.Window? {
    var current: View? = this
    while (current != null) {
        if (current is DialogWindowProvider) {
            return current.window
        }
        current = current.parent as? View
    }
    return null
}
