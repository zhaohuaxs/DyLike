package me.lingci.dy.player.ui.main

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.entity.VersionData
import me.lingci.dy.player.util.AppUtil
import me.lingci.dy.player.util.SpUtil
import me.lingci.lib.base.okhttp.httpGet
import me.lingci.lib.base.util.CodeUtil
import me.lingci.lib.base.util.JsonUtil
import me.lingci.lib.base.util.Log

fun checkAppUpdateOnLaunch(
    activity: FragmentActivity,
    onPrompt: (VersionData) -> Unit
) {
    val sp = SpUtil(activity)
    val today = AppUtil.today()
    if (sp.dayStr.orEmpty().startsWith(today)) return
    activity.lifecycleScope.launch {
        httpGet("https://gitee.com/happycao/static-file/raw/api/app/api/dy_like_version.json")
            .execute()
            .onSuccess { response ->
                val versionData = JsonUtil.toEntityCbc<VersionData>(response)
                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    val versionCode = CodeUtil.versionCode(activity)
                    if (versionCode < versionData.versionCode) {
                        val dayStr = sp.dayStr.orEmpty().split("#")
                        val alreadyHandled = dayStr.size > 1 &&
                            (dayStr[0] == today ||
                                (versionData.type == 0 && dayStr[1] == "${versionData.versionCode}"))
                        // 旧版在这种「首次公告 + 当日未处理」组合下会先后弹两次；
                        // Compose 侧只保留一个弹窗，首次公告优先。
                        val firstAnnouncement = versionData.type == 0 && sp.isFirst
                        if (firstAnnouncement) sp.isFirst = false
                        if (firstAnnouncement || !alreadyHandled) {
                            onPrompt(versionData)
                        }
                    }
                    sp.dayStr = "$today#${versionData.versionCode}"
                }
            }.onFailure { e ->
                sp.dayStr = "$today#"
                Log.d("AppUpdateOnLaunch", "check update failed: ${e.message}", e)
            }
    }
}
