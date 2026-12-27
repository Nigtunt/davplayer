# DavPlayer

**WebDAV 视频播放器 + Komga 漫画阅读器**（Android & iOS），可配合 OpenList / Alist 等 WebDAV 服务与 [Komga](https://komga.org/) 漫画服务器使用。

当前 Android 版本：**v3.4.3（versionCode 22）** · [下载 APK](https://github.com/Nigtunt/davplayer/releases/latest)

---

## 功能特性

### 📺 WebDAV / OpenList 视频

- **多源配置**：支持添加多个 WebDAV 源（名称 / 地址 / 账号 / 密码），浏览页顶栏一键切换
- **目录浏览与文件管理**：文件夹与视频文件列表，支持返回上级 / 主目录 / 手动刷新、独立记忆目录滚动位置、长文件名展开、删除与移动（移动走 OpenList API，避免触发 WebDAV `MOVE` 异常）
- **视频详情与历史**：支持视频详情页与元数据展示；自动记录播放进度，历史页支持续播、跳转目录与删除
- **封面抽帧**：播放后自动从渲染画面截取封面并缓存（iOS 端开播稳定后截取一次，失败按 30 秒退避重试）
- **进度展示**：浏览列表与历史记录均显示缩略图 + 底部渐变进度条
- **跨端进度同步**：支持通过 WebDAV 在 Android / iOS 之间同步视频播放历史与进度（LWW 合并 + 墓碑删除）

### 🎬 播放器

- **解码切换**：支持 **HW+ 直出（默认）** / **HW copy** / **SW 软解（系统软件解码优先，Hi10P/10bit 自动切换 NextLib FFmpeg）**，兼容系统 MediaCodec 不支持的 10bit H.264 等格式
- **倍速播放**：0.5x–3x 切换；**长按屏幕**临时加速，松开恢复
- **手势操作**：单击显示/隐藏控制栏；横向拖动调整进度并实时预览
- **字幕**：支持内嵌字幕渲染与选轨，以及外挂 srt / ass / ssa / vtt（默认打开视频同级目录）
- **全屏与缓冲**：横屏自动沉浸式全屏；针对 WebDAV 网络抖动优化缓冲策略
- **iOS 端**：基于 **MobileVLCKit 3.7.5**（SwiftUI 播放页 + Kotlin 桥接），支持更多封装与图形字幕格式

### 📚 Komga 漫画

- **书库浏览**：继续阅读、最新入库、阅读列表、书库分区首页
- **系列详情**：书籍列表 + 阅读进度，返回列表时按需刷新
- **阅读列表**：浏览阅读列表，支持新建 / 删除列表、添加 / 移除漫画
- **阅读器**：左→右 / 右→左 / 竖向滚动三种模式，双指缩放、双击放大、左右点击翻页
- **进度同步**：本地历史 + Komga 云端 read-progress 双向记录

### 🔄 更新与发版

- **Android 应用内更新**：启动时每日检查 GitHub Releases，弹窗展示更新说明与下载进度，一键调起安装
- **固定签名**：密钥存于 GitHub Secrets（不入库），本地与 CI 同一签名，支持直接覆盖升级
- 发版、签名配置与排查流程详见 [docs/RELEASE.md](docs/RELEASE.md)

### 🔐 隐私与缓存

- **隐私模式**（默认关闭）：启动显示可正常使用的伪装计算器；首次开启需自定义 6–12 位数字暗码（不能以 0 开头），以加盐摘要保存，输入暗码并按 `=` 才进入应用；应用退到后台自动重新上锁
- 漫画封面/页图以 **AES-256-GCM 加密**保存到本地（密钥托管于 Android KeyStore）
- 设置页可查看缓存占用、一键清空、查看最近请求与运行日志

### 🎨 界面（PulseStream UI）

- YouTube 邃黑 / Ins 纯白**双主题**（可跟随系统）
- 珊瑚霓虹红 `#FF0050` 主色 + 品牌渐变进度条（`#FF0050→#FF5B2E→#FF00A0`）
- 紧凑小图列表、胶囊筛选、分组卡片式设置页、播放器渐变蒙层

---

## 技术栈

| 领域 | Android | iOS |
|---|---|---|
| 语言 / UI | Kotlin + Jetpack Compose (Material 3) | Compose Multiplatform + SwiftUI 壳 |
| 播放内核 | Media3 / ExoPlayer `1.11.2` + OkHttp DataSource + NextLib FFmpeg 软解 (`0.8.1`) | MobileVLCKit `3.7.5`（CocoaPods，`xcframework`） |
| WebDAV | OkHttp 手写 PROPFIND + OpenList API 移动 | Ktor PROPFIND 客户端 |
| 漫画接口 | Komga REST API（Basic 认证） | Komga REST API |
| 图片与加密 | Coil `2.6.0` + AES-256-GCM (Android KeyStore) | 自定义解码与缓存（见 `ios/TODO.md`） |
| 本地存储 | JSON 文件 + SharedPreferences | NSUserDefaults / 本地文件 |

---

## 构建

### Android

**环境要求**：JDK 17+，Android SDK（platform-34，build-tools 34.0.0）

```bash
# 本地构建：release 用于发版，debug 仅本地调试
./gradlew :app:assembleRelease
./gradlew :app:assembleDebug

# 产物
app/build/outputs/apk/release/app-release.apk
app/build/outputs/apk/debug/app-debug.apk
```

**系统要求**：Android 7.0（API 24）及以上。

### iOS

独立 Gradle 工程位于 `ios/`（支持 Compose Multiplatform + desktop 单测 + SwiftUI 壳，macOS 上使用 xcodegen + CocoaPods 构建）。详见 [ios/README.md](ios/README.md) 与 [ios/TODO.md](ios/TODO.md)。

### CI / CD

- `.github/workflows/build.yml`：推送到 `main` 自动构建 Android **release APK**（签名密钥来自 GitHub Secrets）
- `.github/workflows/ios.yml`：改动 `ios/**` 或手动触发，构建 iOS **未签名 IPA**
- 发版与签名说明见 [docs/RELEASE.md](docs/RELEASE.md)，项目历史交接与待办见 [docs/STATUS.md](docs/STATUS.md)

---

## 目录结构

```
app/src/main/java/com/davplayer/app/
├── MainActivity.kt          # 浏览 / 历史 / 设置 / 主题与导航
├── VideoDetailActivity.kt   # 视频详情页
├── VideoMeta.kt             # 视频元数据与格式化
├── PlayerActivity.kt        # 视频播放器（手势、倍速、字幕、全屏、抽帧封面）
├── FfmpegRenderersFactory.kt # FFmpeg 软解渲染器工厂
├── VideoDecodeMode.kt       # 解码/输出模式（SW / HW copy / HW+）
├── ReaderActivity.kt        # 漫画阅读器（三种模式、缩放、进度跳转）
├── KomgaUi.kt               # Komga 书架 / 系列 / 阅读列表界面
├── Komga.kt                 # Komga API 客户端
├── Dav.kt                   # WebDAV / OpenList 客户端（浏览、删除、移动）
├── SecureImage.kt           # 加密图片缓存 + Coil 集成
├── Store.kt                 # 配置 / 历史存储
├── Theme.kt                 # PulseStream 双主题设计令牌
├── Update.kt                # 应用内检查更新（GitHub Releases + 下载/安装）
├── Privacy.kt               # 隐私模式：伪装计算器锁屏与锁状态
├── PrivacyPinDialog.kt      # 隐私暗码设置弹窗（加盐摘要存储）
└── Log.kt                   # 运行日志（内存环形缓冲 + HTTP 拦截器）

ios/
├── composeApp/              # Compose Multiplatform 共享 UI / 数据 / 桌面单测
└── iosApp/                  # SwiftUI 工程与 MobileVLCKit 播放层

docs/
├── RELEASE.md               # 发版、签名与排查流程
├── STATUS.md                # 项目交接说明与待办
└── IOS_3.0_UI_CHECKLIST.md  # iOS UI 对齐清单
```

## License

MIT
