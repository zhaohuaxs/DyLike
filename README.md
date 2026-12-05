# DyLike

`DyLike` 是一个 Android 多模块视频播放器，应用入口为 `dy-player`（包名 `me.lingci.dy.player`）。默认使用 Compose 首页，同时保留经典 View/XML 首页作为回退，可在「我的 → 个性化 → 新首页UI」切换。

- 当前版本：`0.3.0`（versionCode `30`）
- 系统要求：Android 7.0（API 24）及以上
- 正式包架构：`arm64-v8a`
- 项目主页及下载链接：https://zhaohuaxs.github.io/dy-like.html
- 反馈群：`811806197`

## 功能概览

- **媒体库**：本地/在线媒体库、媒体扫描、搜索与排序、详情页、播放历史、收藏、播放列表
- **资源库**：本地存储、外置存储、WebDAV、SMB、串流链接
- **播放**：长视频、竖屏短视频、Exo / MPV 双内核、画中画、后台播放、自动连播、片头片尾偏移
- **弹幕**：本地弹幕绑定、XML/压缩包弹幕、样式与字体、过滤词、重复弹幕合并、时间偏移
- **字幕**：外挂字幕加载与字幕样式控制；内嵌字幕和多轨能力取决于播放内核
- **数据与外观**：备份还原、旧数据迁移、桌面图标切换、主题与动态取色
- **双 UI**：Compose 首页为默认入口；经典 View/XML 首页可在设置中切回

## 快速开始

```bash
# 构建正式包（arm64-v8a，R8 混淆）
./gradlew :dy-player:assembleProdRelease

# 构建测试包
./gradlew :dy-player:assembleBetaDebug

# 运行 JVM 单元测试
./gradlew :dy-player:testProdDebugUnitTest
```

正式包输出在 `dy-player/build/outputs/apk/prod/release/`，文件名形如 `DyLike-arm64-v8a-v0.3.0-release.apk`。

Release 签名通过环境变量注入，未配置时会回退到 debug 签名，发布前必须确认产物证书：

- `DYL_ANDROID_KEYSTORE`
- `DYL_ANDROID_KEYSTORE_PASSWORD`
- `DYL_ANDROID_KEY_ALIAS`
- `DYL_ANDROID_KEY_PASSWORD`（缺省时复用 store password）

## 工程结构

| 模块 | 职责 |
|---|---|
| `dy-player` | 主应用：Compose 导航与页面、经典 View 页面、媒体库/资源库、播放页与设置 |
| `lib-base` | 基础 UI、存储抽象（本地/WebDAV/SMB）、网络与工具类 |
| `lib-compose` | Compose 文件选择器 |
| `lib-player/dkplayer-java` | 播放器抽象层与控制器基础 |
| `lib-player/player-ui` | 播放器 UI、控制组件、弹幕与字幕视图 |
| `lib-player/player-exo` | Exo / Media3 播放实现 |
| `lib-player/player-mpv` | MPV 播放实现与 SMB 本地 HTTP 桥接 |
| `lib-dm/dm-view` | 弹幕解析、渲染、样式与 ASS 转换 |
| `lib-common/comm-archive` | 7z / zip / rar 压缩包读取 |

更完整的架构、构建与发布说明见[开发者指南](docs/developer-guide.md)。

## 文档入口

- [用户指南](docs/user-guide.md)：安装、页面说明、播放/弹幕/字幕使用与已知问题
- [开发者指南](docs/developer-guide.md)：模块架构、双 UI 栈、数据层、构建签名与发布流程

## 界面预览

以下截图来自经典 View/XML 首页；0.3.0 默认进入 Compose 首页，新版截图待补充。

<p align="left">
<img src="docs/screenshots/Screenshot_home.jpg" alt="经典首页" width="360" />
<img src="docs/screenshots/Screenshot_media.jpg" alt="媒体库详情" width="360" />
<img src="docs/screenshots/Screenshot_source.jpg" alt="资源库" width="360" />
<img src="docs/screenshots/Screenshot_tool.jpg" alt="设置页" width="360" />
<img src="docs/screenshots/Screenshot_tool_player.jpg" alt="播放器设置" width="360" />
<img src="docs/screenshots/Screenshot_tool_dm.jpg" alt="弹幕设置" width="360" />
<img src="docs/screenshots/Screenshot_media_edit.jpg" alt="媒体库设置" width="360" />
<img src="docs/screenshots/Screenshot_media_short.jpg" alt="短视频媒体库详情" width="360" />
<img src="docs/screenshots/Screenshot_short.jpg" alt="竖屏播放" width="360" />
<img src="docs/screenshots/Screenshot_short_settings.jpg" alt="竖屏播放设置" width="360" />
<img src="docs/screenshots/Screenshot_dm.jpg" alt="弹幕播放" width="540" />
<img src="docs/screenshots/Screenshot_dm_font.jpg" alt="弹幕字体" width="540" />
</p>

## 当前状态与已知问题

- 0.3.x 暂时保留 Compose 与经典 View 两套 UI：新功能优先进入 Compose，经典首页仅做 bug 修复。
- 媒体库/资源库/播放设置仍有部分数据保存在 `SharedPreferences`，Room 3 与旧偏好设置并存。
- SMB 浏览已接入；MPV 内核下 SMB 视频与字幕走本地 HTTP 桥接，Exo 内核下走 Exo 的 SMB 数据源，复杂共享与权限场景仍需回归验证。
- 已知待处理项包括：亮度/音量/进度滑动手感偶发失效、短视频上半区左右分向手势、本地弹幕绑定细节、压缩包弹幕多轨/密码/退出保存、在线媒体库编辑集数列表缺陷。
- `targetSdk = 28`，适合 GitHub 侧载分发；如需上架 Google Play，需要单独升级 targetSdk 并调整存储权限模型。

## 许可证

本项目基于 [MIT License](LICENSE) 开源。
