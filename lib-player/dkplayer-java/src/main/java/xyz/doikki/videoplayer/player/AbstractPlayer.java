package xyz.doikki.videoplayer.player;

import android.content.res.AssetFileDescriptor;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.util.List;
import java.util.Map;

import me.lingci.lib.player.chapter.ChapterNode;

/**
 * 抽象的播放器，继承此接口扩展自己的播放器
 * Created by Doikki on 2017/12/21.
 */
public abstract class AbstractPlayer {

    /**
     * 视频/音频开始渲染
     */
    public static final int MEDIA_INFO_RENDERING_START = 3;

    /**
     * 缓冲开始
     */
    public static final int MEDIA_INFO_BUFFERING_START = 701;

    /**
     * 缓冲结束
     */
    public static final int MEDIA_INFO_BUFFERING_END = 702;

    /**
     * 视频旋转信息
     */
    public static final int MEDIA_INFO_VIDEO_ROTATION_CHANGED = 10001;

    /**
     * 播放器事件回调
     */
    protected PlayerEventListener mPlayerEventListener;

    /**
     * 初始化播放器实例
     */
    public abstract void initPlayer();

    /**
     * 设置播放地址
     *
     * @param path    播放地址
     * @param headers 播放地址请求头
     */
    public abstract void setDataSource(String path, Map<String, String> headers);

    /**
     * 用于播放raw和asset里面的视频文件
     */
    public abstract void setDataSource(AssetFileDescriptor fd);

    /**
     * 播放
     */
    public abstract void start();

    /**
     * 暂停
     */
    public abstract void pause();

    /**
     * 停止
     */
    public abstract void stop();

    /**
     * 准备开始播放（异步）
     */
    public abstract void prepareAsync();

    /**
     * 重置播放器
     */
    public abstract void reset();

    /**
     * 是否正在播放
     */
    public abstract boolean isPlaying();

    /**
     * 调整进度
     */
    public abstract void seekTo(long time);

    /**
     * 释放播放器
     */
    public abstract void release();

    /**
     * 获取当前播放的位置
     */
    public abstract long getCurrentPosition();

    /**
     * 获取视频总时长
     */
    public abstract long getDuration();

    /**
     * 获取缓冲百分比
     */
    public abstract int getBufferedPercentage();

    /**
     * 设置渲染视频的View,主要用于TextureView
     */
    public abstract void setSurface(Surface surface);

    /**
     * 设置渲染视频的View,主要用于SurfaceView
     */
    public abstract void setDisplay(SurfaceHolder holder);

    /**
     * 设置音量
     */
    public abstract void setVolume(float v1, float v2);

    /**
     * 设置是否循环播放
     */
    public abstract void setLooping(boolean isLooping);

    /**
     * 设置其他播放配置
     */
    public abstract void setOptions();

    /**
     * 设置播放速度
     */
    public abstract void setSpeed(float speed);

    /**
     * 获取播放速度
     */
    public abstract float getSpeed();

    /**
     * 获取当前缓冲的网速
     */
    public abstract long getTcpSpeed();

    /**
     * 获取当前已缓存的可播放时长（毫秒），默认不支持返回 0。
     * 仅用于诊断/缓冲可视化，后端可按需覆写。
     */
    public long getCachedDuration() {
        return 0;
    }

    /**
     * 最近一次播放错误的 HTTP 状态码，-1 表示未知/非 HTTP 错误。
     * 用于上层区分 4xx（不应重试）与瞬时网络错误，默认返回 -1 表示不支持。
     */
    public int getLastHttpErrorCode() {
        return -1;
    }

    /**
     * 是否允许在保持 render view 与 native 实例的情况下换源。
     * 默认 false，后端必须显式声明支持，避免改变 Exo/IJK 的既有释放语义。
     */
    public boolean canReuseForNewMedia() {
        return false;
    }

    /**
     * 切换播放源前禁用视频输出，清掉旧帧避免 surface 重建时残影。
     * 默认空实现，仅 mpv 等支持视频轨开关的后端 override。
     * 恢复时机由后端在 loadfile 后自动触发，调用方无需手动 restore。
     */
    public void suppressVideoForSwitch() {
    }

    /**
     * 绑定VideoView
     */
    public void setPlayerEventListener(PlayerEventListener playerEventListener) {
        this.mPlayerEventListener = playerEventListener;
    }

    /**
     * 视频章节信息加载完成
     */
    public static final int MEDIA_INFO_CHAPTERS_LOADED = 10002;

    public interface PlayerEventListener {

        void onError();

        void onCompletion();

        void onInfo(int what, int extra);

        void onPrepared();

        void onVideoSizeChanged(int width, int height);

        /**
         * 章节信息加载完成回调
         */
        default void onChaptersLoaded(List<ChapterNode> chapters) {
        }

    }

}
