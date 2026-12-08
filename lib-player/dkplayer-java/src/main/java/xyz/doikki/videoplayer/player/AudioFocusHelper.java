package xyz.doikki.videoplayer.player;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * 音频焦点改变监听
 */
final class AudioFocusHelper implements AudioManager.OnAudioFocusChangeListener {

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final WeakReference<BaseVideoView> mWeakVideoView;

    private final AudioManager mAudioManager;

    private final AudioFocusRecoveryPolicy mPolicy = new AudioFocusRecoveryPolicy();
    private int mCurrentFocus = 0;

    AudioFocusHelper(@NonNull BaseVideoView videoView) {
        mWeakVideoView = new WeakReference<>(videoView);
        mAudioManager = (AudioManager) videoView.getContext().getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    @Override
    public void onAudioFocusChange(final int focusChange) {
        if (mCurrentFocus == focusChange) {
            return;
        }

        //由于onAudioFocusChange有可能在子线程调用，
        //故通过此方式切换到主线程去执行
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                handleAudioFocusChange(focusChange);
            }
        });

        mCurrentFocus = focusChange;
    }

    private void handleAudioFocusChange(int focusChange) {
        final BaseVideoView videoView = mWeakVideoView.get();
        if (videoView == null) {
            return;
        }
        AudioFocusEvent event = AudioFocusEvent.fromAndroid(focusChange);
        if (event == null) {
            return;
        }
        List<AudioFocusAction> actions = mPolicy.onFocusChange(event, videoView.isPlaying());
        for (AudioFocusAction action : actions) {
            switch (action) {
                case RESUME:
                    videoView.start();
                    break;
                case PAUSE:
                    videoView.pause();
                    break;
                case PAUSE_FOR_TRANSIENT:
                    videoView.pauseForTransientFocusLoss();
                    break;
                case DUCK:
                    if (!videoView.isMute()) {
                        videoView.setVolume(0.1f, 0.1f);
                    }
                    break;
                case RESTORE_VOLUME:
                    if (!videoView.isMute()) {
                        videoView.setVolume(1.0f, 1.0f);
                    }
                    break;
            }
        }
    }

    /**
     * Requests to obtain the audio focus.
     *
     * @return true only when focus is currently held. A delayed grant is reported through
     * {@link #onAudioFocusChange(int)} so playback can resume after the interruption.
     */
    boolean requestFocus() {
        if (!mPolicy.needsRequest()) {
            return true;
        }

        if (mAudioManager == null) {
            return false;
        }

        int status = mAudioManager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        boolean granted = AudioManager.AUDIOFOCUS_REQUEST_GRANTED == status;
        if (granted) {
            mCurrentFocus = AudioManager.AUDIOFOCUS_GAIN;
        }
        return mPolicy.onFocusRequestResult(granted);
    }

    boolean hasFocus() {
        return mPolicy.hasFocus();
    }

    /**
     * Requests the system to drop the audio focus. Reset all state so a later manual play can
     * request focus again; otherwise LOSS would permanently disable foreground playback.
     */
    void abandonFocus() {
        mPolicy.abandon();
        mCurrentFocus = AudioManager.AUDIOFOCUS_NONE;
        if (mAudioManager != null) {
            mAudioManager.abandonAudioFocus(this);
        }
    }
}