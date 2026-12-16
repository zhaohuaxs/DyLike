package me.lingci.dy.player.ui.compose.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.R
import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.core.MpvRenderMode
import me.lingci.dy.player.core.ShortTitleStrategy
import me.lingci.dy.player.ui.compose.components.GroupLabel
import me.lingci.dy.player.ui.compose.components.Segment
import me.lingci.dy.player.ui.compose.components.SegmentedRow
import me.lingci.dy.player.ui.compose.components.SettingRow
import me.lingci.dy.player.ui.compose.components.SliderRow
import me.lingci.dy.player.ui.compose.components.ToggleRow
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.DyLikeType
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import me.lingci.dy.player.util.ShortTitleFormatter
import java.util.Locale

/**
 * 设置项分段：每一段都是 `LazyListScope` 扩展，拼进对应分类详情页的 LazyColumn。
 *
 * 分段拆开写，是为了顺序调整、单独 Preview，以及同一个段被两处复用时不必复制代码
 * （`playbackSettings` 就同时给「播放」页与 Preview 用）。
 *
 * 约定：段首的分组标签由调用页给；段内需要细分时才自己加。
 */

// ---------- 播放与进度 ----------

fun LazyListScope.playbackSettings(
    state: PlaybackSettingsState,
    onChange: (PlaybackSettingsState) -> Unit,
    onOpenLongVideoControls: () -> Unit,
    /** 打开「后台播放」时请求通知权限（API 33+），否则用户开了也看不到媒体通知 */
    onBackgroundPlayEnabled: () -> Unit,
    /** 短视频标题策略：参数多且带实时预览，走独立对话框，与旧 ShortTitleStrategyDialog 对齐 */
    onEditShortTitle: () -> Unit
) {
    item {
        ToggleRow(
            stringResource(R.string.hint_long_video_mode),
            stringResource(R.string.hint_long_short_video_desc),
            state.longVideoMode
        ) { onChange(state.copy(longVideoMode = it)) }
    }
    item { GroupLabel(stringResource(R.string.settings_section_short_video)) }
    item {
        ToggleRow(
            stringResource(R.string.hint_short_random),
            stringResource(R.string.hint_short_random_desc),
            state.shortRandom
        ) { onChange(state.copy(shortRandom = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_lab_short_auto_load_progress),
            stringResource(R.string.hint_lab_short_auto_load_progress_desc),
            state.shortAutoLoadProgress
        ) { onChange(state.copy(shortAutoLoadProgress = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_short_keep_portrait),
            stringResource(R.string.hint_short_keep_portrait_desc),
            state.shortKeepPortrait
        ) { onChange(state.copy(shortKeepPortrait = it)) }
    }
    item {
        SettingRow(
            title = stringResource(R.string.hint_short_title_strategy),
            summary = stringResource(
                R.string.settings_playback_short_title_current,
                ShortTitleStrategy.fromValue(state.shortTitleStrategy).displayName
            ),
            value = stringResource(R.string.action_adjust),
            onClick = onEditShortTitle
        )
    }
    item { GroupLabel(stringResource(R.string.settings_section_audio)) }
    item {
        ToggleRow(
            stringResource(R.string.hint_audio_fade),
            stringResource(R.string.hint_audio_fade_desc),
            state.audioFadeEnabled
        ) { onChange(state.copy(audioFadeEnabled = it)) }
    }
    item {
        val fadeOptions = fadeSegments()
        SegmentedRow(
            title = stringResource(R.string.hint_audio_fade_in_duration),
            desc = stringResource(R.string.hint_audio_fade_in_duration_desc),
            options = fadeOptions,
            selected = state.audioFadeInDuration,
            enabled = state.audioFadeEnabled,
            // 0.5s / 1s / 1.5s / 2s 都是两个字符，一行四格放得下，排成两行反而更长
            perLine = 4
        ) { onChange(state.copy(audioFadeInDuration = it)) }
    }
    item {
        val fadeOptions = fadeSegments()
        SegmentedRow(
            title = stringResource(R.string.hint_audio_fade_out_duration),
            desc = stringResource(R.string.hint_audio_fade_out_duration_desc),
            options = fadeOptions,
            selected = state.audioFadeOutDuration,
            enabled = state.audioFadeEnabled,
            perLine = 4
        ) { onChange(state.copy(audioFadeOutDuration = it)) }
    }

    // 音频之后才是长视频其余项：短视频与音频排在长视频分组下方，
    // 第一个开关自带「长视频模式」标题，这里不再重复同名的分组标签
    item {
        ToggleRow(
            stringResource(R.string.hint_auto_next),
            stringResource(R.string.hint_auto_next_desc),
            state.autoNext
        ) { onChange(state.copy(autoNext = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_loop_list),
            stringResource(R.string.hint_loop_list_desc),
            state.loopList
        ) { onChange(state.copy(loopList = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_long_video_pip),
            stringResource(R.string.hint_long_video_pip_desc),
            state.longVideoPip
        ) { onChange(state.copy(longVideoPip = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_lab_long_video_portrait),
            stringResource(R.string.hint_lab_long_video_portrait_desc),
            state.longVideoPortrait
        ) { onChange(state.copy(longVideoPortrait = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_long_video_bg_play),
            stringResource(R.string.hint_long_video_bg_play_desc),
            state.longVideoBackgroundPlay
        ) { on ->
            onChange(state.copy(longVideoBackgroundPlay = on))
            if (on) onBackgroundPlayEnabled()
        }
    }
    item {
        SettingRow(
            title = stringResource(R.string.settings_long_video_controls_title),
            summary = stringResource(R.string.settings_long_video_controls_desc),
            value = stringResource(R.string.settings_enter),
            onClick = onOpenLongVideoControls
        )
    }

}

fun LazyListScope.longVideoControlSettings(
    state: PlaybackSettingsState,
    onChange: (PlaybackSettingsState) -> Unit
) {
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_screenshot),
            stringResource(R.string.settings_long_video_show_screenshot_desc),
            state.longVideoShowScreenshot
        ) { onChange(state.copy(longVideoShowScreenshot = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_media_info),
            stringResource(R.string.settings_long_video_show_media_info_desc),
            state.longVideoShowMediaInfo
        ) { onChange(state.copy(longVideoShowMediaInfo = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_danmaku_tools),
            stringResource(R.string.settings_long_video_show_danmaku_tools_desc),
            state.longVideoShowDanmakuTools
        ) { onChange(state.copy(longVideoShowDanmakuTools = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_time_sync),
            stringResource(R.string.settings_long_video_show_time_sync_desc),
            state.longVideoShowTimeSync
        ) { onChange(state.copy(longVideoShowTimeSync = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_smooth_curve),
            stringResource(R.string.settings_long_video_show_smooth_curve_desc),
            state.longVideoShowSmoothCurve
        ) { onChange(state.copy(longVideoShowSmoothCurve = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_status_info),
            stringResource(R.string.settings_long_video_show_status_info_desc),
            state.longVideoShowStatusInfo
        ) { onChange(state.copy(longVideoShowStatusInfo = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_long_video_show_manual_pip),
            stringResource(R.string.settings_long_video_show_manual_pip_desc),
            state.longVideoShowManualPip
        ) { onChange(state.copy(longVideoShowManualPip = it)) }
    }
}

@Composable
private fun fadeSegments(): List<Segment<Int>> = listOf(
    Segment(500, stringResource(R.string.settings_playback_duration_500)),
    Segment(1000, stringResource(R.string.settings_playback_duration_1000)),
    Segment(1500, stringResource(R.string.settings_playback_duration_1500)),
    Segment(2000, stringResource(R.string.settings_playback_duration_2000))
)

// ---------- 播放内核 ----------

/**
 * 先选「给谁配」，再选内核，最后只显示这个组合自己的选项。
 *
 * 内核是枚举不是开关；把 Exo 的网络栈和 MPV 的 vo 摆在同一屏，用户分不清哪项对当前内核有效。
 */
fun LazyListScope.kernelSettings(
    state: KernelSettingsState,
    onChange: (KernelSettingsState) -> Unit,
    shortTarget: Boolean,
    onShortTarget: (Boolean) -> Unit
) {
    // 存量数据里可能还留着 AUTO（旧枚举），界面按 Exo 显示，避免「两个都没选中」
    val rawCore = if (shortTarget) state.shortVideoCore else state.longVideoCore
    val core = if (rawCore == DyPlayerCore.MPV) DyPlayerCore.MPV else DyPlayerCore.EXO
    val coreOptions = listOf(
        Segment(DyPlayerCore.EXO, "Exo"),
        Segment(DyPlayerCore.MPV, "MPV")
    )

    item {
        SegmentedRow(
            title = stringResource(R.string.settings_kernel_target),
            desc = stringResource(R.string.settings_kernel_target_desc),
            options = listOf(
                Segment(false, stringResource(R.string.settings_section_long_video)),
                Segment(true, stringResource(R.string.settings_section_short_video))
            ),
            selected = shortTarget
        ) { onShortTarget(it) }
    }
    item {
        SegmentedRow(
            title = if (shortTarget) {
                stringResource(R.string.settings_kernel_short_video)
            } else {
                stringResource(R.string.settings_kernel_long_video)
            },
            desc = if (shortTarget) {
                stringResource(R.string.settings_kernel_short_video_desc)
            } else {
                stringResource(R.string.settings_kernel_long_video_desc)
            },
            options = coreOptions,
            selected = core
        ) {
            onChange(if (shortTarget) state.copy(shortVideoCore = it) else state.copy(longVideoCore = it))
        }
    }

    if (core == DyPlayerCore.MPV) {
        item { GroupLabel(stringResource(R.string.settings_kernel_mpv)) }
        item {
            SegmentedRow(
                title = stringResource(R.string.settings_kernel_mpv_output),
                desc = stringResource(R.string.settings_kernel_mpv_output_desc),
                options = listOf(
                    Segment(MpvVideoOutput.Gpu, "gpu"),
                    Segment(MpvVideoOutput.GpuNext, "gpu-next")
                ),
                selected = state.mpvOutput
            ) { onChange(state.copy(mpvOutput = it)) }
        }
        item {
            SegmentedRow(
                title = stringResource(R.string.settings_kernel_mpv_hwdec),
                desc = stringResource(R.string.settings_kernel_mpv_hwdec_desc),
                options = listOf(
                    Segment(MpvHwdec.Auto, stringResource(R.string.settings_kernel_mpv_hwdec_auto)),
                    Segment(MpvHwdec.MediaCodec, "MediaCodec"),
                    Segment(MpvHwdec.MediaCodecCopy, "MediaCodec-Copy"),
                    Segment(MpvHwdec.Off, stringResource(R.string.settings_kernel_mpv_hwdec_off))
                ),
                selected = state.mpvHwdec
            ) { onChange(state.copy(mpvHwdec = it)) }
        }
        // MPV 的渲染视图由 player-mpv 提供，Surface / Texture 都保持容器尺寸、比例交给 MPV；
        // 顺序读只影响长视频
        if (!shortTarget) {
            item {
                ToggleRow(
                    stringResource(R.string.hint_lab_mpv_sequential_read),
                    stringResource(R.string.hint_lab_mpv_sequential_read_desc),
                    state.mpvSequentialRead
                ) { onChange(state.copy(mpvSequentialRead = it)) }
            }
        }
        item {
            SegmentedRow(
                title = stringResource(R.string.settings_kernel_mpv_render),
                desc = stringResource(R.string.settings_kernel_mpv_render_desc),
                options = listOf(
                    Segment(MpvRenderMode.SURFACE, "Surface"),
                    Segment(MpvRenderMode.TEXTURE, "Texture")
                ),
                selected = state.mpvRenderMode
            ) { onChange(state.copy(mpvRenderMode = it)) }
        }
        if (shortTarget) {
            item { SettingsNoteLine(stringResource(R.string.settings_kernel_short_mpv_note)) }
        }
    } else {
        item { GroupLabel(stringResource(R.string.settings_kernel_exo)) }
        if (!shortTarget) {
            item {
                SegmentedRow(
                    title = stringResource(R.string.settings_kernel_exo_network),
                    desc = stringResource(R.string.settings_kernel_exo_network_desc),
                    options = listOf(
                        Segment(
                            ExoNetworkRoute.System,
                            stringResource(R.string.settings_kernel_exo_network_system)
                        ),
                        Segment(ExoNetworkRoute.OkHttp, "OkHttp")
                    ),
                    selected = state.exoNetwork
                ) { onChange(state.copy(exoNetwork = it)) }
            }
            item {
                SegmentedRow(
                    title = stringResource(R.string.settings_kernel_exo_render),
                    desc = stringResource(R.string.settings_kernel_exo_render_desc),
                    options = listOf(
                        Segment(false, "Texture"),
                        Segment(true, "Surface")
                    ),
                    selected = state.exoRenderSurface
                ) { onChange(state.copy(exoRenderSurface = it)) }
            }
        } else {
            item {
                SegmentedRow(
                    title = stringResource(R.string.settings_kernel_short_render),
                    desc = stringResource(R.string.settings_kernel_short_render_desc),
                    options = listOf(
                        Segment(false, stringResource(R.string.settings_kernel_short_render_default)),
                        Segment(true, stringResource(R.string.settings_kernel_short_render_crop))
                    ),
                    selected = state.shortCropRender
                ) { onChange(state.copy(shortCropRender = it)) }
            }
        }
        item {
            ToggleRow(
                stringResource(R.string.hint_lab_mpv_super_resolution),
                stringResource(R.string.hint_lab_mpv_super_resolution_desc),
                state.exoSharpen
            ) { onChange(state.copy(exoSharpen = it)) }
        }
        item {
            SliderRow(
                title = stringResource(
                    R.string.settings_kernel_exo_sharpen_strength,
                    String.format(Locale.US, "%.1f", state.exoSharpenStrength)
                ),
                desc = stringResource(R.string.settings_kernel_exo_sharpen_strength_desc),
                value = state.exoSharpenStrength,
                valueRange = 0f..3f,
                // 31 个档位 = 0.0/0.1/…/3.0，恢复旧输入框的 0.1 步进（原先 steps=5 只能取 0.5 的倍数）
                steps = 29,
                enabled = state.exoSharpen
            ) { onChange(state.copy(exoSharpenStrength = it)) }
        }
    }

    // TLS 证书校验是两个内核共用的开关：MPV 侧是 tls-verify，Exo 侧只有 OkHttp 数据源能改证书校验，
    // 所以放在内核分组之外，切内核不会把它藏起来。
    item {
        ToggleRow(
            stringResource(R.string.settings_kernel_skip_tls_verify),
            stringResource(R.string.settings_kernel_skip_tls_verify_desc),
            state.skipTlsVerify
        ) { onChange(state.copy(skipTlsVerify = it)) }
    }

    item { SettingsNoteLine(stringResource(R.string.settings_kernel_note)) }
}

// ---------- 媒体库与显示 ----------

fun LazyListScope.librarySettings(
    state: LibrarySettingsState,
    onChange: (LibrarySettingsState) -> Unit
) {
    item {
        ToggleRow(
            stringResource(R.string.hint_video_detail),
            stringResource(R.string.hint_video_detail_desc),
            state.videoDetailMode
        ) { onChange(state.copy(videoDetailMode = it)) }
    }
    item {
        SegmentedRow(
            title = stringResource(R.string.settings_library_cover_ratio),
            desc = stringResource(R.string.settings_library_cover_ratio_desc),
            options = listOf(Segment("3:4", "3:4"), Segment("1:1", "1:1"), Segment("4:3", "4:3")),
            selected = state.coverRatio
        ) { onChange(state.copy(coverRatio = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_lab_cover_show_hidden),
            stringResource(R.string.hint_lab_cover_show_hidden_desc),
            state.coverShowHidden
        ) { onChange(state.copy(coverShowHidden = it)) }
    }

}

// ---------- 弹幕 ----------

fun LazyListScope.danmakuSettings(
    state: DanmakuSettingsState,
    onChange: (DanmakuSettingsState) -> Unit,
    onPickFont: () -> Unit,
    onEditFilter: () -> Unit,
    onEditMerge: () -> Unit
) {
    item {
        // 旧弹幕页的第一项：解析模式决定非法字符（& <）是跳过还是报错，属于全局行为
        ToggleRow(
            stringResource(R.string.hint_dm_xml_lenient),
            stringResource(R.string.hint_dm_xml_lenient_desc),
            state.xmlLenient
        ) { onChange(state.copy(xmlLenient = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_dm_gradient),
            stringResource(R.string.settings_dm_gradient_toggle_desc, state.gradientRatio.toString()),
            state.gradient
        ) { onChange(state.copy(gradient = it)) }
    }
    item {
        SliderRow(
            title = stringResource(R.string.settings_dm_gradient_ratio, state.gradientRatio),
            desc = stringResource(R.string.settings_dm_gradient_ratio_desc),
            value = state.gradientRatio.toFloat(),
            valueRange = 0f..100f,
            steps = 99,
            enabled = state.gradient
        ) { onChange(state.copy(gradientRatio = it.toInt())) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_dm_gradient_text_color),
            stringResource(R.string.hint_dm_gradient_text_color_desc),
            state.keepTextColor
        ) { onChange(state.copy(keepTextColor = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_dm_stroke_multiple),
            stringResource(R.string.hint_dm_stroke_multiple_desc, strokeLabel(state.strokeMultiple)),
            state.strokeMultipleMode
        ) { onChange(state.copy(strokeMultipleMode = it)) }
    }
    item {
        SliderRow(
            title = stringResource(
                R.string.settings_dm_stroke_multiple,
                strokeLabel(state.strokeMultiple)
            ),
            desc = stringResource(R.string.settings_dm_stroke_multiple_desc),
            value = state.strokeMultiple,
            valueRange = 1f..3f,
            enabled = state.strokeMultipleMode
        ) { onChange(state.copy(strokeMultiple = it)) }
    }

    item { GroupLabel(stringResource(R.string.settings_dm_section_font)) }
    item {
        ToggleRow(
            stringResource(R.string.hint_dm_font),
            stringResource(R.string.settings_dm_font_toggle_desc),
            state.fontMode
        ) { onChange(state.copy(fontMode = it)) }
    }
    item {
        // 选字体是「动作」不是开关，所以是 SettingRow；选完会自动打开上面的开关
        val fontName = state.fontName.ifBlank { stringResource(R.string.settings_dm_font_default) }
        SettingRow(
            stringResource(R.string.settings_dm_font_pick),
            stringResource(R.string.settings_dm_font_pick_desc, fontName),
            stringResource(R.string.action_select),
            onPickFont
        )
    }
    if (state.fontPath.isNotBlank()) {
        // 选错了得能退回去：文件选择器只能挑新文件，没有「不选」这条路
        item {
            SettingRow(
                stringResource(R.string.settings_dm_font_reset),
                stringResource(R.string.settings_dm_font_reset_desc),
                stringResource(R.string.action_clear),
                { onChange(state.copy(fontPath = "", fontName = "", fontMode = false)) }
            )
        }
    }

    item { GroupLabel(stringResource(R.string.settings_dm_section_behavior)) }
    item {
        ToggleRow(
            stringResource(R.string.settings_dm_merge),
            stringResource(R.string.settings_dm_merge_desc),
            state.mergeMode
        ) { onChange(state.copy(mergeMode = it)) }
    }
    item {
        // 阈值原来是「长按开关弹双 SeekBar 对话框」，没有任何可见提示；
        // 现在是一行可见的入口，副标题直接写当前两个阈值
        SettingRow(
            stringResource(R.string.settings_dm_merge_threshold),
            stringResource(
                R.string.settings_dm_merge_threshold_desc,
                state.mergeShow,
                state.mergeTop
            ),
            stringResource(R.string.action_adjust),
            onEditMerge
        )
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_dm_show_time),
            stringResource(R.string.settings_dm_show_time_desc),
            state.showTime
        ) { onChange(state.copy(showTime = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_dm_show_fps),
            stringResource(R.string.settings_dm_show_fps_desc),
            state.showFps
        ) { onChange(state.copy(showFps = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.settings_dm_filter),
            stringResource(R.string.settings_dm_filter_desc),
            state.filterMode
        ) { onChange(state.copy(filterMode = it)) }
    }
    item {
        SettingRow(
            stringResource(R.string.settings_dm_filter_words),
            if (state.filterKeywords.isEmpty()) {
                stringResource(R.string.settings_dm_filter_words_empty)
            } else {
                stringResource(R.string.settings_dm_filter_words_count, state.filterKeywords.size)
            },
            stringResource(R.string.action_edit),
            onEditFilter
        )
    }
}

private fun strokeLabel(value: Float): String = String.format(Locale.US, "%.2f", value)

// ---------- 实验室 ----------

fun LazyListScope.labSettings(
    state: LabSettingsState,
    onChange: (LabSettingsState) -> Unit,
    onShowDisplayInfo: () -> Unit
) {
    item {
        ToggleRow(
            stringResource(R.string.hint_lab_auto_play_on_launch),
            stringResource(R.string.hint_lab_auto_play_on_launch_desc),
            state.autoPlayOnLaunch
        ) { onChange(state.copy(autoPlayOnLaunch = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_lab_short_video_blur_background),
            stringResource(R.string.hint_lab_short_video_blur_background_desc),
            state.shortVideoBlurBackground
        ) { onChange(state.copy(shortVideoBlurBackground = it)) }
    }
    item {
        // SMB 源在 MPV 内核下需要走本地 HTTP 桥；这里留一个回滚开关，关闭后 SMB 退回 Exo
        ToggleRow(
            stringResource(R.string.hint_lab_mpv_smb_playback),
            stringResource(R.string.hint_lab_mpv_smb_playback_desc),
            state.mpvSmbPlayback
        ) { onChange(state.copy(mpvSmbPlayback = it)) }
    }
    item {
        ToggleRow(
            stringResource(R.string.hint_debug_mode),
            stringResource(R.string.hint_debug_mode_desc),
            state.debugMode
        ) { onChange(state.copy(debugMode = it)) }
    }
    item {
        SettingRow(
            title = stringResource(R.string.hint_lab_display_info),
            summary = stringResource(R.string.hint_lab_display_info_desc),
            value = stringResource(R.string.action_view),
            onClick = onShowDisplayInfo
        )
    }
}

// ---------- 共用小件 ----------

/** 行内说明：比 GroupLabel 轻，用来解释「什么时候生效」这类信息，别塞进每行 desc */
@Composable
fun SettingsNoteLine(text: String) {
    val c = LocalDyLikeColors.current
    Text(
        text,
        style = DyLikeType.meta,
        color = c.textTertiary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    )
}

/** 标题策略预览用的示例文件名：两条带分隔符（覆盖 "-" 与 "_"），一条不带分隔符（暴露「第二行不存在」的边界） */
private val shortTitlePreviewExamples = listOf(
    "UP-VLOG-这是一段文字.mp4",
    "UP_VLOG_这也是一段文字.mp4",
    "这还是一段文字.mp4"
)

private val shortTitleMaxLinesOptions = listOf(0, 2, 3, 4, 5)

/**
 * 短视频标题策略：对齐旧 [me.lingci.dy.player.ui.tool.ShortTitleStrategyDialog]。
 *
 * 六项参数（策略 / 分隔符 / 首行正则 / 最大行数 / 首行开头文本 / 第二行开头文本）必须一起确认，
 * 因为格式化器是组合生效的——单独改分隔符再改策略会让中间态看起来像坏掉。
 */
@Composable
fun ShortTitleStrategyDialog(
    strategy: Int,
    delimiter: String,
    regex: String,
    maxLines: Int,
    prefix: String,
    prefixLine2: String,
    onDismiss: () -> Unit,
    onConfirm: (
        strategy: Int,
        delimiter: String,
        regex: String,
        maxLines: Int,
        prefix: String,
        prefixLine2: String
    ) -> Unit
) {
    val c = LocalDyLikeColors.current
    var strategyValue by rememberSaveable { mutableStateOf(strategy) }
    var delimiterValue by rememberSaveable { mutableStateOf(delimiter) }
    var regexValue by rememberSaveable { mutableStateOf(regex) }
    var maxLinesValue by rememberSaveable { mutableStateOf(maxLines) }
    var prefixValue by rememberSaveable { mutableStateOf(prefix) }
    var prefixLine2Value by rememberSaveable { mutableStateOf(prefixLine2) }

    val currentStrategy = ShortTitleStrategy.fromValue(strategyValue)
    // 开头文本只在会真的拆行/提行的策略下有意义，RAW 原样显示时置灰
    val prefixEnabled = currentStrategy != ShortTitleStrategy.RAW
    val previewText = shortTitlePreviewExamples.joinToString("\n") { example ->
        "• " + ShortTitleFormatter.format(
            example,
            currentStrategy,
            delimiterValue,
            regexValue,
            maxLinesValue,
            prefixValue,
            prefixLine2Value
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(stringResource(R.string.hint_short_title_strategy_dialog), color = c.textPrimary)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.hint_short_title_strategy_desc),
                    style = DyLikeType.meta,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                ShortTitleStrategySelector(
                    strategy = currentStrategy,
                    onSelect = { strategyValue = it.value }
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = delimiterValue,
                    // 格式化器只接受单字符，这里直接截断，避免用户输入多字符后静默回退 "-"
                    onValueChange = { delimiterValue = it.take(1) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.hint_short_title_strategy_delimiter)) },
                    supportingText = {
                        Text(stringResource(R.string.hint_short_title_strategy_delimiter_desc))
                    },
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = regexValue,
                    onValueChange = { regexValue = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = currentStrategy == ShortTitleStrategy.REGEX_FIRST,
                    label = { Text(stringResource(R.string.hint_short_title_strategy_regex)) },
                    supportingText = {
                        Text(stringResource(R.string.hint_short_title_strategy_regex_desc))
                    },
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                SegmentedRow(
                    title = stringResource(R.string.hint_short_title_strategy_max_lines),
                    options = shortTitleMaxLinesOptions.map { value ->
                        Segment(
                            value,
                            if (value == 0) {
                                stringResource(R.string.settings_playback_short_title_max_lines_none)
                            } else {
                                value.toString()
                            }
                        )
                    },
                    selected = maxLinesValue,
                    perLine = shortTitleMaxLinesOptions.size
                ) { maxLinesValue = it }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = prefixValue,
                    // 换行会破坏「拼到第几行」的语义，输入时直接剔除；其余按字面保留（含首尾空格）
                    onValueChange = { prefixValue = it.replace("\n", "").replace("\r", "") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = prefixEnabled,
                    label = { Text(stringResource(R.string.hint_short_title_strategy_prefix)) },
                    supportingText = {
                        Text(stringResource(R.string.hint_short_title_strategy_prefix_desc))
                    },
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = prefixLine2Value,
                    onValueChange = { prefixLine2Value = it.replace("\n", "").replace("\r", "") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = prefixEnabled,
                    label = { Text(stringResource(R.string.hint_short_title_strategy_prefix_line2)) },
                    supportingText = {
                        Text(stringResource(R.string.hint_short_title_strategy_prefix_line2_desc))
                    },
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.hint_short_title_strategy_preview),
                    style = DyLikeType.meta,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    previewText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textPrimary
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        strategyValue,
                        delimiterValue,
                        regexValue,
                        maxLinesValue,
                        prefixValue,
                        prefixLine2Value
                    )
                }
            ) {
                Text(stringResource(R.string.action_confirmed))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/** 策略下拉：4 个选项用按钮组在弹窗里会挤成省略号，这里沿用旧 Spinner 的形态 */
@Composable
private fun ShortTitleStrategySelector(
    strategy: ShortTitleStrategy,
    onSelect: (ShortTitleStrategy) -> Unit
) {
    val c = LocalDyLikeColors.current
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.hint_short_title_strategy_mode),
            style = MaterialTheme.typography.titleSmall,
            color = c.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    strategy.displayName,
                    modifier = Modifier.weight(1f),
                    color = c.textPrimary,
                    textAlign = TextAlign.Start
                )
                Icon(Icons.Default.ArrowDropDown, null, tint = c.textSecondary)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                ShortTitleStrategy.entries.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item.displayName) },
                        onClick = {
                            onSelect(item)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

/** 过滤词表：一行一个词，比旧页面的 chip 输入更适合批量粘贴 */
@Composable
fun FilterWordsDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val c = LocalDyLikeColors.current
    var text by rememberSaveable(initial) { mutableStateOf(initial.joinToString("\n")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(stringResource(R.string.settings_dm_filter_words_title), color = c.textPrimary)
        },
        text = {
            Column {
                Text(
                    stringResource(R.string.settings_dm_filter_words_edit_desc),
                    style = DyLikeType.meta,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    minLines = 6,
                    maxLines = 12
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(parseFilterWords(text)) }) {
                Text(stringResource(R.string.action_confirmed))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * 合并阈值：两个滑杆替代旧 `DmMergeOptionDialog` 的双 SeekBar。
 *
 * 下限沿用旧弹窗（显示 ≥2、转顶部 ≥5），上限 20 / 50。滑杆只在本地改，
 * 点「确认」才写回，取消就等于没动过。
 */
@Composable
fun MergeThresholdDialog(
    show: Int,
    top: Int,
    onDismiss: () -> Unit,
    onConfirm: (show: Int, top: Int) -> Unit
) {
    val c = LocalDyLikeColors.current
    var showValue by rememberSaveable { mutableFloatStateOf(show.toFloat()) }
    var topValue by rememberSaveable { mutableFloatStateOf(top.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Text(stringResource(R.string.settings_dm_merge_threshold_title), color = c.textPrimary)
        },
        text = {
            Column {
                ThresholdSlider(
                    label = stringResource(R.string.hint_dm_merge_show, showValue.toInt().toString()),
                    value = showValue,
                    range = 2f..20f,
                    steps = 17
                ) { showValue = it }
                Spacer(Modifier.height(10.dp))
                ThresholdSlider(
                    label = stringResource(R.string.hint_dm_merge_top, topValue.toInt().toString()),
                    value = topValue,
                    range = 5f..50f,
                    steps = 44
                ) { topValue = it }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.settings_dm_merge_threshold_note),
                    style = DyLikeType.meta,
                    color = c.textTertiary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(showValue.toInt(), topValue.toInt()) }) {
                Text(stringResource(R.string.action_confirmed))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun ThresholdSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit
) {
    val c = LocalDyLikeColors.current
    Text(label, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        steps = steps,
        colors = SliderDefaults.colors(
            thumbColor = c.accent,
            activeTrackColor = c.accent,
            inactiveTrackColor = c.track
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun parseFilterWords(raw: String): List<String> = raw
    .lineSequence()
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .distinct()
    .toList()

// ---------- Preview ----------

@Preview(showBackground = true, backgroundColor = 0xFF101014, heightDp = 1400)
@Composable
private fun SettingsSectionsPreview() {
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        LazyColumn {
            item { GroupLabel(stringResource(R.string.settings_section_playback)) }
            playbackSettings(
                state = PlaybackSettingsState(audioFadeEnabled = true),
                onChange = {},
                onOpenLongVideoControls = {},
                onBackgroundPlayEnabled = {},
                onEditShortTitle = {}
            )
            item { GroupLabel(stringResource(R.string.settings_kernel_title)) }
            kernelSettings(
                state = KernelSettingsState(exoSharpen = true, exoSharpenStrength = 1.6f),
                onChange = {},
                shortTarget = false,
                onShortTarget = {}
            )
            item { GroupLabel(stringResource(R.string.settings_danmaku_title)) }
            danmakuSettings(
                state = DanmakuSettingsState(filterKeywords = listOf("前排", "考古")),
                onChange = {},
                onPickFont = {},
                onEditFilter = {},
                onEditMerge = {}
            )
        }
    }
}
