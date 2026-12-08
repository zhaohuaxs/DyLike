package me.lingci.lib.player.mpv.smb

/**
 * 外部轨道 bridge 流的归属表：轨道路径 -> bridge streamId。
 *
 * MPV 切源、移除轨道或重复注册同一路径时，必须精确释放旧流；
 * 仅靠一个裸 Map 会在覆盖同 key 时泄漏上一个 stream。
 */
internal class ExternalTrackBridgeRegistry(
    private val release: (String) -> Unit = SmbHttpBridge::release,
) {

    private val streams = mutableMapOf<String, String>()

    /** 登记轨道流；同一路径重复登记时先释放旧流。 */
    fun track(path: String, streamId: String) {
        streams.put(path, streamId)?.let(release)
    }

    /** 释放指定路径对应的流，返回被释放的 streamId；路径为空或不存在时返回 null。 */
    fun releasePath(path: String?): String? {
        val streamId = path?.let(streams::remove) ?: return null
        release(streamId)
        return streamId
    }

    /** 切源/释放播放器时清空全部外部轨道流，返回释放数量。 */
    fun releaseAll(): Int {
        if (streams.isEmpty()) return 0
        val count = streams.size
        streams.values.forEach(release)
        streams.clear()
        return count
    }

    fun size(): Int = streams.size
}
