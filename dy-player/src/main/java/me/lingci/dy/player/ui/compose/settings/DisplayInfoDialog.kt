package me.lingci.dy.player.ui.compose.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.R
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import java.util.Locale

@Composable
fun DisplayInfoDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val info = remember(context) { context.readDisplayInfo() }
    val colors = LocalDyLikeColors.current
    val hdrLabels = info.hdrTypes.map { type -> stringResource(type.labelRes) }
    val hdrText = if (hdrLabels.isEmpty()) {
        stringResource(R.string.display_info_hdr_none)
    } else {
        hdrLabels.joinToString("\n")
    }
    val maxLuminance = info.maxLuminance.luminanceText()
    val maxAverageLuminance = info.maxAverageLuminance.luminanceText()
    val minLuminance = info.minLuminance.luminanceText()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.display_info_title),
                color = colors.textPrimary
            )
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = hdrText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.display_info_luminance),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.display_info_luminance_max, maxLuminance),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Text(
                    text = stringResource(R.string.display_info_luminance_max_average, maxAverageLuminance),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                Text(
                    text = stringResource(R.string.display_info_luminance_min, minLuminance),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_confirmed))
            }
        }
    )
}

@Composable
private fun Float.luminanceText(): String {
    return if (this == HdrCapabilities.INVALID_LUMINANCE) {
        stringResource(R.string.display_info_luminance_unavailable)
    } else {
        stringResource(
            R.string.display_info_luminance_value,
            String.format(Locale.US, "%.2f", this)
        )
    }
}

private data class DisplayInfo(
    val hdrTypes: List<DisplayHdrType>,
    val maxLuminance: Float,
    val maxAverageLuminance: Float,
    val minLuminance: Float
)

private enum class DisplayHdrType(@param:StringRes val labelRes: Int) {
    Invalid(R.string.display_info_hdr_invalid),
    DolbyVision(R.string.display_info_hdr_dolby_vision),
    Hdr10(R.string.display_info_hdr_hdr10),
    Hlg(R.string.display_info_hdr_hlg),
    Hdr10Plus(R.string.display_info_hdr_hdr10_plus)
}

private fun Context.readDisplayInfo(): DisplayInfo {
    val capabilities = hdrCapabilities()
    return DisplayInfo(
        hdrTypes = supportedHdrTypes().toList().mapNotNull { it.toDisplayHdrType() },
        maxLuminance = capabilities?.desiredMaxLuminance ?: HdrCapabilities.INVALID_LUMINANCE,
        maxAverageLuminance = capabilities?.desiredMaxAverageLuminance ?: HdrCapabilities.INVALID_LUMINANCE,
        minLuminance = capabilities?.desiredMinLuminance ?: HdrCapabilities.INVALID_LUMINANCE
    )
}

@Suppress("DEPRECATION")
private fun Context.supportedHdrTypes(): IntArray {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> display.mode.supportedHdrTypes
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> display.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
        else -> supportedHdrTypesLegacy()
    }
}

@Suppress("DEPRECATION")
private fun Context.supportedHdrTypesLegacy(): IntArray {
    val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    return displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
}

private fun Context.hdrCapabilities(): HdrCapabilities? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display.hdrCapabilities
    } else {
        hdrCapabilitiesLegacy()
    }
}

@Suppress("DEPRECATION")
private fun Context.hdrCapabilitiesLegacy(): HdrCapabilities? {
    val displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    return displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities
}

private fun Int.toDisplayHdrType(): DisplayHdrType? = when (this) {
    HdrCapabilities.HDR_TYPE_INVALID -> DisplayHdrType.Invalid
    HdrCapabilities.HDR_TYPE_DOLBY_VISION -> DisplayHdrType.DolbyVision
    HdrCapabilities.HDR_TYPE_HDR10 -> DisplayHdrType.Hdr10
    HdrCapabilities.HDR_TYPE_HLG -> DisplayHdrType.Hlg
    HdrCapabilities.HDR_TYPE_HDR10_PLUS -> DisplayHdrType.Hdr10Plus
    else -> null
}

@Preview(showBackground = true)
@Composable
private fun DisplayInfoDialogPreview() {
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        DisplayInfoDialog(onDismiss = {})
    }
}
