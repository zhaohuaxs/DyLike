package me.lingci.dy.player.ui.compose.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.lingci.dy.player.util.AppUtil

@Composable
fun DyLikeTheme(
    mode: ThemeMode,
    brand: BrandHue,
    dynamicColor: Boolean,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val dynamicScheme = remember(dynamicColor, dark) {
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
    }
    // 必须 remember：否则每次重组都产生新实例，既让下面的 remember(colors) 失效，
    // 又因 LocalDyLikeColors 是 staticCompositionLocalOf 而触发整棵子树重组
    val colors = remember(dark, brand, dynamicScheme) {
        dyLikeColors(dark, brand, dynamicScheme?.primary, dynamicScheme?.onPrimary)
    }
    val playerColors = remember(brand, dynamicScheme) {
        dyLikeColors(true, brand, dynamicScheme?.primary, dynamicScheme?.onPrimary)
    }
    val scheme = remember(colors) { dyLikeScheme(colors) }
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, view, dark) {
        val activity = context.findActivity()
        val window = if (view.isInEditMode) null else activity?.window
        if (activity == null || window == null) {
            onDispose {}
        } else {
            applySystemBarAppearance(window, view, dark)
            // 播放页启动时宿主会加上黑幕并切黑系统栏，返回前台后恢复主题系统栏并撤掉黑幕。
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    AppUtil.dismissPlayerCurtain(activity)
                    applySystemBarAppearance(window, view, dark)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    CompositionLocalProvider(
        LocalDyLikeColors provides colors,
        LocalPlayerColors provides playerColors
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography,
            shapes = DyLikeShapes,
            content = content
        )
    }
}

/**
 * 非 Compose 环境解析主题模式对应的深浅：供独立 Activity（如 lib-compose 文件选择页）使用。
 * 与 [DyLikeTheme] 的 `mode -> dark` 判断保持同一语义。
 */
internal fun resolveDyLikeDark(context: Context, mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.System ->
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/**
 * 给独立 Activity 构造与 [DyLikeTheme] 一致的配色（三态模式 + 品牌色 + 动态取色），
 * 经 lib-compose 的 FilePickerTheme.provider 注入，保证文件选择页与应用内主题统一。
 */
fun dyLikeStandaloneScheme(
    context: Context,
    mode: ThemeMode,
    brand: BrandHue,
    dynamicColor: Boolean,
): ColorScheme {
    val dark = resolveDyLikeDark(context, mode)
    val dynamicScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
    val colors = dyLikeColors(dark, brand, dynamicScheme?.primary, dynamicScheme?.onPrimary)
    return dyLikeScheme(colors)
}

internal fun dyLikeScheme(c: DyLikeColors): ColorScheme {
    val base = if (c.dark) darkColorScheme() else lightColorScheme()
    val accentContainer = if (c.dark) {
        lerp(c.surfaceRaised, c.accent, .16f)
    } else {
        lerp(c.surfaceRaised, c.accent, .08f)
    }
    return base.copy(
        primary = c.accent,
        onPrimary = c.onAccent,
        primaryContainer = accentContainer,
        onPrimaryContainer = c.textPrimary,
        inversePrimary = c.accent,
        secondary = c.textSecondary,
        onSecondary = c.background,
        secondaryContainer = c.surfaceRaised,
        onSecondaryContainer = c.textPrimary,
        tertiary = c.info,
        onTertiary = if (c.dark) c.background else Color.White,
        tertiaryContainer = c.surfaceRaised,
        onTertiaryContainer = c.textPrimary,
        background = c.background,
        onBackground = c.textPrimary,
        surface = c.surface,
        onSurface = c.textPrimary,
        surfaceVariant = c.surfaceRaised,
        onSurfaceVariant = c.textSecondary,
        surfaceTint = Color.Transparent,
        inverseSurface = c.textPrimary,
        inverseOnSurface = c.background,
        outline = c.textTertiary,
        outlineVariant = c.hairline,
        error = if (c.dark) Color(0xFFFFB4AB) else Color(0xFFBA1A1A),
        onError = if (c.dark) Color(0xFF690005) else Color.White,
        errorContainer = if (c.dark) Color(0xFF93000A) else Color(0xFFFFDAD6),
        onErrorContainer = if (c.dark) Color(0xFFFFDAD6) else Color(0xFF410002),
        surfaceContainerLowest = c.background,
        surfaceContainerLow = c.surface,
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceRaised,
        surfaceContainerHighest = c.surfaceOverlay,
        scrim = Color.Black
    )
}

internal fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Suppress("DEPRECATION")
private fun applySystemBarAppearance(window: Window, view: View, dark: Boolean) {
    window.statusBarColor = android.graphics.Color.TRANSPARENT
    window.navigationBarColor = android.graphics.Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
    }
    WindowCompat.getInsetsController(window, view).apply {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}