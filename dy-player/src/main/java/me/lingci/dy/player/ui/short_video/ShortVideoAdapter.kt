package me.lingci.dy.player.ui.short_video

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.recyclerview.widget.RecyclerView
import me.lingci.dy.player.databinding.ItemShortVideoBinding
import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.util.ShortTitleFormatter
import me.lingci.dy.player.view.ShortVideoControlView

/**
 * 短视频item
 */
class ShortVideoAdapter(
    private val mVideoData: List<VideoData>
) : RecyclerView.Adapter<ShortVideoAdapter.ViewHolder>() {

    private var mOnShortVideoListener: ShortVideoControlView.OnShortVideoListener? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemShortVideoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding).apply {
            itemView.tag = this
        }
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bindItem(mVideoData[position])
        holder.binding.shortVideoView.setOnLikeClickListener(mOnShortVideoListener)
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        holder.clearBlurBackground()
    }

    override fun getItemCount(): Int {
        return mVideoData.size
    }

    fun setOnShortVideoListener(listener: ShortVideoControlView.OnShortVideoListener) {
        mOnShortVideoListener = listener
    }

    fun changeVisibility() {
        if (itemCount > 0) {
            notifyItemRangeChanged(0, itemCount)
        }
    }

    class ViewHolder(
        val binding: ItemShortVideoBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        lateinit var mVideoData: VideoData
        private var blurBackgroundMediaId: String? = null

        init {
            itemView.tag = this
        }

        fun bindItem(item: VideoData) {
            // 同一条目刷新（如 changeVisibility 触发的重绑）保留已就绪的模糊背景，换条目时清掉旧图。
            if (blurBackgroundMediaId != item.id) clearBlurBackground()
            mVideoData = item
            binding.shortVideoView.changeVisibility()
            binding.shortVideoView.setTitle(ShortTitleFormatter.format(item.name))
            binding.shortVideoView.setLike(item.like)

        }

        val shortVideoControlView: ShortVideoControlView
            get() = binding.shortVideoView
        val playerContainer: FrameLayout
            get() = binding.container

        val boundVideoId: String?
            get() = if (::mVideoData.isInitialized) mVideoData.id else null

        /** 0 号位固定留给模糊背景层，播放器视图压在它之上、控制层之下。 */
        fun addPlayerView(view: View) {
            playerContainer.addView(view, 1)
        }

        fun hasBlurBackgroundFor(mediaId: String): Boolean =
            blurBackgroundMediaId == mediaId && binding.blurBackground.visibility == View.VISIBLE

        fun showBlurBackground(bitmap: Bitmap, mediaId: String) {
            binding.blurBackground.setImageBitmap(bitmap)
            (binding.blurBackground.drawable as? BitmapDrawable)?.setFilterBitmap(true)
            binding.blurBackground.visibility = View.VISIBLE
            blurBackgroundMediaId = mediaId
        }

        fun clearBlurBackground() {
            binding.blurBackground.setImageDrawable(null)
            binding.blurBackground.visibility = View.GONE
            blurBackgroundMediaId = null
        }
    }

}
