# DyLike 开发者指南

本文面向继续开发 `DyLike` / `dy-player` 的开发者。当前版本 `0.3.1`（versionCode `31`），应用入口为 Compose 首页。

## 仓库结构

```text
DyLike/
├─ dy-player/                  # 主应用：Compose 首页，旧 View 页面已移除
├─ lib-base/                   # 基础 UI、存储抽象、网络与工具
├─ lib-compose/                # Compose 文件选择器
├─ lib-player/
│  ├─ dkplayer-java/           # 播放器抽象层与控制器基础
│  ├─ player-ui/               # 播放器 UI、控制组件、弹幕/字幕视图
│  ├─ player-exo/              # Exo / Media3 实现
│  └─ player-mpv/              # MPV 实现与 SMB 本地 HTTP 桥接
├─ lib-dm/
│  └─ dm-view/                 # 弹幕解析、渲染与 ASS 转换
└─ lib-common/
   └─ comm-archive/            # 7z / zip / rar 压缩包读取
```

仓库已不再包含 `player-ijk`、`dm-down`、`app`、`dm-tool`、`sql-ye` 等本地/历史模块；`settings.gradle.kts` 中的模块列表才是当前可构建范围。

## 模块依赖

```text
dy-player
├─ lib-base
├─ lib-compose ────────────── lib-base
├─ lib-player:player-ui ───── lib-base, lib-dm:dm-view, dkplayer-java
├─ lib-player:player-exo ──── lib-base, dkplayer-java, Media3
├─ lib-player:player-mpv ──── lib-base, dkplayer-java, mpv-android-lib
└─ lib-dm:dm-view ─────────── lib-base, lib-common:comm-archive
```

## UI 栈

应用只有 Compose 一个入口，旧 View/XML 页面已全部删除。

### Compose 入口

- 启动 Activity：`dy-player/src/main/java/me/lingci/dy/player/ui/compose/MainComposeActivity.kt`
- 导航宿主：`dy-player/src/main/java/me/lingci/dy/player/ui/compose/navigation/AppNavHost.kt`
- 路由常量：同文件的 `object Dest`
- 主页面：`library`（媒体库）、`sources`（资源库）、`me`（我的）
- 主要二级页：详情、历史、收藏、播放列表、浏览器、扫描、弹幕绑定、迁移、关于、图标
- 设置页：`settings/playback`、`settings/longVideoControls`、`settings/library`、`settings/kernel`、`settings/danmaku`、`settings/lab`、`settings/backup`

Compose 页面集中在 `ui/compose/` 下，按 `library`、`sources`、`me`、`settings`、`detail`、`history`、`likes`、`playlist`、`browser`、`scan`、`danmaku_binding`、`theme_screen` 等包拆分。

### 旧 View 页面清理结果

- 旧首页：`MainActivity`、`MediaFragment`、`SourceFragment`、`SettingFragment`、`activity_main`、`mobile_navigation`、旧底部导航菜单已删除
- 旧二级页：媒体库、扫描、历史、播放列表、文件浏览、资源源、媒体详情/添加、工具设置、关于、图标、迁移、弹幕绑定页面及其专属 Dialog/Adapter/布局已删除，Manifest 不再登记这些 Activity
- 保留的 View 代码只服务于播放链路与共享能力：`ShortVideoActivity`、`LongVideoActivity`、`MediaHelper`、弹幕绑定数据模型与匹配器
- 短视频页弹层已迁移到 Compose：`ui/compose/short_video/` 下的 `ShortSettingsSheet`、`TimerCloseSheet`、`ShortCommentSheet`、`ShortMoreSheet`、`ShortVideoFileDialogs`；播放页仍用 View/ViewPager2，`ComposeView` 只做全屏浮层。旧 `ShortSettingsDialog`/`ShortCommentDialog`/`ShortMoreDialog`/`TimerCloseDialog`/`RenameDialog` 及对应布局已删除
- 版本更新弹窗已迁移到 Compose：`ui/compose/components/VersionUpdateDialog.kt`；`AppUpdateOnLaunch` 只保留检查、节流与触发弹窗的逻辑，旧 `VersionDialog`/`dialog_verison.xml` 已删除
- `PlaybackService` 通知在没有来源 Activity 时以 `MainComposeActivity` 兜底
- `SpUtil.launchComposeHome` 已移除；备份恢复会忽略旧数据里的该字段
- 快捷入口：`util/AppShortcuts.kt` 在启动时注册动态桌面快捷方式（自动播放 / 播放历史），`service/AutoPlayTileService.kt` 提供快速设置磁贴；两者发出的一次性 action 由 `MainComposeActivity` 消费一次

## 播放架构

```text
AbstractPlayer
├─ AndroidMediaPlayer        # dkplayer-java 内置
├─ ExoMediaPlayer → CustomExoMediaPlayer
└─ MpvMediaPlayer

BaseVideoView<AbstractPlayer>
└─ CustomVideoView

BaseVideoController → GestureVideoController
├─ StandardVideoController
└─ ShortVideoController
```

关键文件：

| 文件 | 职责 |
|---|---|
| `lib-player/dkplayer-java/.../player/AbstractPlayer.java` | 播放器抽象层 |
| `lib-player/dkplayer-java/.../player/BaseVideoView.java` | 播放器视图基类 |
| `lib-player/player-ui/.../widget/videoview/CustomVideoView.kt` | 播放器视图实现 |
| `lib-player/player-exo/.../exo/CustomExoMediaPlayer.kt` | Exo / Media3 实现 |
| `lib-player/player-mpv/.../mpv/MpvMediaPlayer.kt` | MPV 实现 |
| `lib-player/player-mpv/.../mpv/render/MpvSurfaceRenderView.kt` | MPV 专用 SurfaceView 渲染视图（无闪屏） |
| `lib-player/player-mpv/.../mpv/render/MpvTextureRenderView.kt` | MPV 专用 TextureView 渲染视图（支持 View 变换） |
| `dy-player/.../ui/long_video/LongVideoActivity.kt` | 长视频播放页 |
| `dy-player/.../ui/short_video/ShortVideoActivity.kt` | 短视频播放页 |
| `dy-player/.../view/LongVideoControlView.java` | 长视频控制条 |
| `dy-player/.../view/ShortVideoControlView.java` | 短视频控制条 |
| `dy-player/.../service/PlaybackService.kt` | 后台播放与通知 |
| `dy-player/.../ui/long_video/PiPActionReceiver.kt` | 画中画动作 |

长视频与短视频可以分别选择内核（Exo / MPV）。SMB 在 MPV 内核下通过 `MpvMediaPlayer` 的本地 HTTP 桥接读取；选择 Exo 或桥接不可用时会回退到 Exo 的 SMB 数据源。

MPV 的渲染视图在设置里可选 Surface / Texture，两者都由 player-mpv 自有实现且保持容器尺寸，画面比例与旋转统一交给 MPV；Texture 模式在 Surface 尺寸变化时会把 `android-surface-size` 同步给 MPV 并重绑 Surface。模式保存在 `MpvRenderMode`（`mpvRenderMode` 偏好键），旧布尔键 `labMpvSpecialRender` 首次读取时一次性迁移。

外挂字幕与音轨统一由 `ExternalSubtitleLoader` 处理；`player-mpv` 通过 `lib-player/player-mpv/.../mpv/smb/ExternalTrackBridgeRegistry.kt` 管理桥接，Exo 通过 `CustomExoMediaPlayer.attachExternalAudio()` 合并音轨并在下一次 `onTracksChanged` 选中新轨道。

## 弹幕与字幕

- 弹幕显示：`lib-dm/dm-view/.../DmFlowView.java`
- 解析：`BiliDanmakuParser.kt`、`MultiDanmakuParser.kt`
- 转换：`DanmakuConverter.kt`（B 站 XML → ASS）
- 播放器侧组件：`lib-player/player-ui/.../widget/component/DanmakuControlView.kt`
- 绑定与匹配：`dy-player/.../ui/danmaku_binding/`
- 字幕：`lib-player/player-ui/.../view/SubtitleView.kt`、`lib-player/player-ui/.../widget/component/SubtitleControlView.kt`
- 外挂字幕与音轨：`dy-player/.../util/ExternalSubtitleLoader.kt`、`TrackPanelControlView.kt`
- 字幕排版：`lib-player/dkplayer-java/.../capability/PlayerCapabilities.kt` 的 `SubtitleLayoutCapability` / `SubtitleLayoutSpec`、`dy-player/.../ui/short_video/ShortVideoSubtitleSizing.kt`
- 远程弹幕缓存：`dy-player/.../util/RemoteDmCache.kt`（`DmTrack` 记录 `remoteStorageId` / `remotePath`，本地路径仅作可重建缓存）

## 数据层

- Room 3.0.3（`androidx.room3`），数据库类 `dy-player/.../room/AppDatabase.kt`
- 当前库版本 `3`，schema 已签入 `dy-player/schemas/me.lingci.dy.player.room.AppDatabase/`
- `DatabaseManager.kt` 注册了 `MIGRATION_1_2` 与 `MIGRATION_2_3`，升级必须保留迁移，不能改用 destructive migration
- 偏好设置仍由 `SpUtil` / `SpBase` / `SharedPreferences` 承担；媒体库、历史、收藏、播放列表等主体数据已进入 Room
- JSON 栈已统一到 kotlinx.serialization；新代码不要重新引入 Gson
- 备份还原使用 `BackupsScreen` / `BackupsViewModel`；`BackupSettingsFragment` 已随旧 View UI 删除，恢复时要兼容旧偏好字段

## 开发环境

- Android Studio Panda `2025.3.3` 或兼容版本
- JDK `17`
- Gradle Wrapper `9.3.1`
- Android Gradle Plugin `9.1.0`
- Kotlin `2.2.20`，KSP `2.3.6`
- `compileSdk = 36`，`minSdk = 24`，`targetSdk = 28`（dy-player/app/dm-tool；`sql-ye` 35、`app-test` 33）
- Room `3.0.3`，Media3 `1.9.0`
- Compose BOM `2024.12.01`
- MPV `mpv-android-lib 0.1.12`
- SMB `jcifs-ng 2.1.10`

当前 `dy-player`：

- `applicationId`：`me.lingci.dy.player`
- `versionName`：`0.3.1`
- `versionCode`：`31`

`beta` flavor 会追加 `.debug` 包名后缀和 `-d` 版本后缀，可与正式包共存。

## 构建与签名

```bash
# 正式包（arm64-v8a，R8 + 资源压缩）
./gradlew :dy-player:assembleProdRelease

# 测试包（额外包含 x86_64）
./gradlew :dy-player:assembleBetaDebug

# JVM 单元测试（当前没有 androidTest 源码）
./gradlew :dy-player:testProdDebugUnitTest
```

正式包输出：

```text
dy-player/build/outputs/apk/prod/release/
├─ DyLike-arm64-v8a-v0.3.1-release.apk
├─ dy-player-prod-universal-release.apk
└─ output-metadata.json
```

Release 签名从环境变量读取：

- `DYL_ANDROID_KEYSTORE`
- `DYL_ANDROID_KEYSTORE_PASSWORD`
- `DYL_ANDROID_KEY_ALIAS`
- `DYL_ANDROID_KEY_PASSWORD`（缺省时复用 store password）

未设置 `DYL_ANDROID_KEYSTORE` 时，`release` 构建会回退到 debug 签名。**发布前必须用 `apksigner verify --print-certs` 确认证书与上一版一致。**

混淆规则在 `dy-player/proguard-rules.pro`，R8 mapping 输出在 `dy-player/build/outputs/mapping/prodRelease/mapping.txt`，需要归档给 Bugly 符号化。

## 发布流程

1. 更新 `dy-player/build.gradle.kts` 的 `versionCode` / `versionName`
2. 同步 `README.md`、`docs/user-guide.md`、`docs/developer-guide.md` 中的版本信息
3. 运行 `testProdDebugUnitTest` 与 `assembleProdRelease`
4. 校验 APK 版本、签名证书和 `mapping.txt`
5. 提交并推送 `main`，打 `vX.Y.Z` tag
6. 创建 GitHub Release，上传 arm64 正式包和 release notes
7. 更新应用内更新检查使用的 `dy_like_version.json`（versionCode、versionName、下载地址）
8. 真机覆盖安装上一版，回归 Compose 首页、长/短视频、SMB/WebDAV、PiP 与弹幕

## 测试与回归重点

JVM 单元测试分布在各模块的 `src/test`：

- `dy-player`：播放请求标识与播放源解析、后台播放状态机、旧数据迁移、Compose 媒体库分页/选择裁剪/恢复键/缩略图比例、批量重命名、资源凭据归一、弹幕绑定与匹配、首帧模糊、短视频方向策略与字幕尺寸、扁平目录扫描、短标题格式化、HTML 文本、播放列表编解码、系列键
- `lib-dm/dm-view`：ASS 边距换算、B 站 XML 解析、XML 清洗/转换/合并
- `lib-base`：SMB 认证上下文与可拖动流、MD5、文件名比较
- `lib-player/dkplayer-java`：音频焦点恢复策略
- `lib-player/player-mpv`：外部音轨/字幕桥接注册表、HTTP Range、SMB 桥接服务
- `lib-common/comm-archive`：压缩包文件名编码修复

没有 `androidTest` 源码，播放器与 UI 仍以真机回归为主。涉及播放器修改时至少覆盖：

- 本地视频、串流链接、WebDAV、SMB
- Exo 与 MPV 两个内核
- 长视频与短视频
- 画中画、后台播放、切集与字幕/弹幕同步

## 已知技术债与风险

- **未使用资源**：旧页面删除后仍可能残留少量字符串/图标，继续用 lint 的 `UnusedResources` 清单清理，不要直接靠猜删资源
- **大文件**：`LongVideoActivity` 约 2500 行、`ShortVideoActivity` 约 2400 行，播放会话、字幕、弹幕、历史逻辑混在 Activity 内，后续可抽 `PlayerSessionHost`
- **单例并发**：`DatabaseManager` 的 Room 单例只有 `@Volatile`，没有同步保护，首次并发访问可能创建多个数据库实例
- **质量门禁**：`lint` 配置为 `abortOnError = false`、`checkReleaseBuilds = false`，没有 detekt/ktlint，重复代码与超长方法不会被 CI 拦截
- **安全基线**：WebDAV 当前对任意证书信任并跳过主机名校验；`allowBackup = true` 且 Room 中密码以明文存储；全局允许明文 HTTP
- **targetSdk 28**：依赖 legacy storage 与 `requestLegacyExternalStorage`，只适合 GitHub 侧载；上架 Google Play 需要单独升级并迁移存储权限模型
- **MPV 遗留**：缓冲百分比兜底量纲、章节回调线程、init 后 `setOption` 返回值被忽略等问题仍待处理
- **文件选择器**：dy-player 使用 `lib-compose` 的 `FileSelectorActivity`；`lib-base` 同名旧实现已无调用方（app-test/dm-tool 均已 Compose 化），可按需清理

## 参与开发

欢迎通过 Issue、Pull Request 参与：

- 播放器内核与播放稳定性
- 弹幕、字幕与媒体库体验
- WebDAV / SMB / 串流接入
- 未使用资源继续瘦身与 Compose 收敛
- 文档、截图、测试与问题排查

## 鸣谢

- [DKVideoPlayer](https://github.com/Doikki/DKVideoPlayer)
- [DanDanPlayForAndroid](https://github.com/xyoye/DanDanPlayForAndroid)

## 返回

- [返回 README](../README.md)
