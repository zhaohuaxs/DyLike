package me.lingci.dy.player.ui.compose.short_video

import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.awaitCancellation

/**
 * Compose 弹窗会创建独立 Window。把弹窗窗口配置成与短视频页一致的
 * “透明系统栏 + 内容边到边”，但不改变系统栏显隐：
 * 系统栏在默认状态下本就可见，弹窗窗口无需先唤醒再隐藏，避免长按弹窗时导航栏闪动。
 *
 * 先等一帧再查找 Window：组合阶段视图树可能还没 attach，过早查找会拿不到 Dialog Window。
 * 输入法弹出或窗口重新获得焦点时系统栏外观可能被系统重置，因此在焦点恢复时重新应用透明栏配置。
 */
@Composable
internal fun TransparentDialogBarsEffect() {
    val view = LocalView.current
    LaunchedEffect(view) {
        withFrameNanos { }
        val dialogWindow = view.findDialogWindow() ?: return@LaunchedEffect

        applyTransparentBars(dialogWindow)
        dialogWindow.decorView.post { applyTransparentBars(dialogWindow) }

        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) applyTransparentBars(dialogWindow)
        }
        dialogWindow.decorView.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        try {
            awaitCancellation()
        } finally {
            dialogWindow.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
}

@Suppress("DEPRECATION")
private fun applyTransparentBars(dialogWindow: Window) {
    WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
    dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    val cutoutMode = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        else -> null
    }
    if (cutoutMode != null && dialogWindow.attributes.layoutInDisplayCutoutMode != cutoutMode) {
        dialogWindow.attributes = dialogWindow.attributes.apply {
            layoutInDisplayCutoutMode = cutoutMode
        }
    }
    dialogWindow.statusBarColor = Color.TRANSPARENT
    dialogWindow.navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        dialogWindow.isStatusBarContrastEnforced = false
        dialogWindow.isNavigationBarContrastEnforced = false
    }
    WindowCompat.getInsetsController(dialogWindow, dialogWindow.decorView).apply {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
    }
}

private fun View.findDialogWindow(): Window? {
    var current: View? = this
    while (current != null) {
        if (current is DialogWindowProvider) {
            return current.window
        }
        current = current.parent as? View
    }
    return null
}
