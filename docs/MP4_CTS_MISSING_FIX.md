# 缺少 `ctts` 的 B 帧 MP4 低帧率掉帧问题：根因与修复方案

> 状态：v3.4.5（合并提交 `89387e5`，PR #8）已修复缺 `ctts` 坏文件，但随后在 [Issue #9](https://github.com/Nigtunt/davplayer/issues/9) 中确认其自检测存在 P0 误伤回归（会误开于多 GOP / 非 30fps 的正常带 `ctts` B 帧及纯 IPPP 视频）。**已于 Android v3.4.6（versionCode 25）完成 `Mp4PocTimestampFix.kt` 三态重构与回归测试补齐并正式发布。**
> 中间验证版本 `v3.4.2`、`v3.4.3`、`v3.4.4` 的 GitHub Release 与 tag 已清理。

---

## 1. 现象与影响范围

在部分 WebDAV / OpenList 视频源上，个别 MP4 文件在 DavPlayer（Android）内出现：

- **软解（`c2.android.avc.decoder`）、硬解（`c2.qti.avc.decoder`）、HW copy、HW+ 直出全部表现为帧率低（FPS 低）**，画面一顿一顿，而不是缓冲转圈式的停顿；
- 播放进度（`currentPosition`）仍按 1x 时间正常前进；
- 日志中稳定出现 `DROP dropped=50 in xxxx ms`（约每 7–10 秒报一次掉 50 帧，折合每秒约丢 5–6 帧，30fps 被压成约 24fps）；
- 播放位置随机拖进度 / 切换解码模式时也持续出现。

典型样本特征（以出问题的 `489155.com@FC2PPV-5010565.mp4` 为例）：

| 指标 | 实测值 |
|---|---|
| 设备 | HONOR MAG-AN00（骁龙 8 Gen2），Android 17 / API 37，屏幕当前刷新率 90Hz |
| 视频编码 | H.264 High@L4.0（`avc1.640028`），1920×1080，8bit yuv420p，约 6Mbps（峰值秒码率约 14Mbps） |
| 帧率与时间基 | `timescale = 30000`，`stts` 单条 `(128404, 1001)`，恒定 CFR `30000/1001` |
| B 帧 | 存在大量 B slice（解码输出统计有 B 帧，且各 IDR 组内 `POC/2` 构成 `0..n-1` 排列） |
| 关键缺陷 | `stbl` 子盒为 `stsd, stts, stss, stsc, stsz, stco` —— **没有 `ctts`** |
| edit list（`edts`） | `media_time = 2002`（2 帧）、`segment_duration = 4,284,347 ms`（128,402 帧间隔） |
| SPS（POC 相关） | `pic_order_cnt_type = 0`、`log2_max_pic_order_cnt_lsb_minus4 = 2`（`MaxPicOrderCntLsb = 64`）、`log2_max_frame_num_minus4 = 0`、`frame_mbs_only_flag = 1` |

同时观察到：

- **同设备上其他视频完全正常**（普通 MP4 有 `ctts`，或无 B 帧）；
- **其他播放器的 FFmpeg 软解不卡，硬解也卡**；
- 日志显示卡顿发生时**网络吞吐 34–137Mbps**（远高于视频码率）、缓冲余量 `ahead` 有数秒到数十秒、**无音频 underrun**。

---

## 2. 根因分析

### 2.1 容器层：B 帧解码顺序 ≠ 显示顺序，缺 `ctts` 导致容器 PTS 错误

H.264 含 B 帧时，一个 B 帧需要同时参考过去和未来的参考帧，因此**解码顺序**与**显示顺序**不同。
ISO/IEC 14496-12（MP4）中：

- `stts` 给出**解码时间（DTS）**的累加间隔；
- `ctts` 给出每个样本相对 DTS 的**合成时间偏移（composition offset）**；
- 样本的真实显示时间（PTS）应为：`PTS = DTS + cttsOffset`。

当码流含 B 帧但 **`ctts` 缺失**时，Media3 `BoxParser` 中 `timestamps[i] = timestampTimeUnits + 0`，即容器把每个样本的时间戳直接给成了**按解码顺序单调递增的 DTS**。但按 H.264 显示顺序排列后，这些容器时间戳对应的顺序是乱的，例如解码输出序列携带的时间戳出现：

```
0.033s → 0.000s → 0.067s → 0.167s → 0.133s → 0.200s → 0.100s
```

### 2.2 MediaCodec 与 ExoPlayer：为什么软解硬解一起掉帧

- **MediaCodec（软解 `c2.android.avc.decoder` 和硬解 `c2.qti.avc.decoder` 相同）**：
  解码器内部按 DPB / POC 决定输出帧的**显示顺序**，但每帧输出时携带的 `presentationTimeUs` 是**输入 buffer 的时间戳原样回传**。容器给的是错表，解码器输出的时间戳自然非单调（来回倒跳）。
- **ExoPlayer（Media3 `MediaCodecVideoRenderer` + `VideoFrameReleaseControl`）**：
  - 以音频时钟为播放主时钟，`earlyUs` 为帧相对时钟的提前量（再做 vsync 对齐）；
  - `shouldDropOutputBuffer` 当 `earlyUs < -30_000`（落后时钟超过 30ms，`MIN_EARLY_US_LATE_THRESHOLD`）时返回 `FRAME_RELEASE_DROP`，直接丢弃该帧；
  - 丢帧计数 `droppedFrames` 累计到 `maxDroppedFramesToNotify`（50，由 `DefaultRenderersFactory` 传入）才回调一次 `onDroppedVideoFrames` → 所以日志里总是 `dropped=50`、间隔数秒。
  - 因为音频时钟正常、解码器本身很快，ExoPlayer 通过持续丢“迟到帧”追赶音频时钟，最终表现为**播放位置正常走、画面 FPS 降低**。

### 2.3 为什么其他播放器“软解不卡、硬解卡”

- **FFmpeg 软解**不完全依赖容器 PTS，它用 slice 里的 **POC（Picture Order Count）** 自行推导显示顺序和时间戳，绕开了缺失的 `ctts`；
- **走 MediaCodec 硬解**（包括其他播放器）则和 DavPlayer 一样吃下错误的容器 PTS → 一样丢帧。

所以结论是：

> **根因在文件封装漏了 `ctts`；MediaCodec 与 ExoPlayer 是按标准封装假设在工作；播放器（本 App）要补的是对这种不规范封装的兼容兜底。**

---

## 3. 排查过程复盘与排除过的错误假设

这次排查经历了几个被证据否定的假设，记录下来避免后续重走弯路：

| 阶段 | 做法 | 结果与结论 |
|---|---|---|
| v3.4.1 | SW 改为优先系统软件 MediaCodec，封面缩放/编码与历史读写移到后台线程，同步恢复节流 | 只减少了主线程卡顿，低 FPS 掉帧不变（这些改动本身仍有价值，已保留） |
| v3.4.2（验证版，已删除） | 加大读超时与缓冲、加诊断日志（PLAY / DROP / NET / AUDIO / LOAD） | 日志证明：吞吐 34–137Mbps、缓冲充足、无音频 underrun、软硬解都以相同速度 DROP → **排除网络瓶颈、解码算力不足、音频输出** |
| v3.4.3（验证版，已删除） | 怀疑 Android 17 下 Media3 1.4.1 旧版 `VSyncSampler`（后台 Choreographer）vsync 对齐问题，升级 Media3 到 1.11.2、compileSdk 36 | `3.4.3` 日志中 DROP 速率与模式几乎不变 → **排除 Media3 版本 / vsync 采样问题**（Media3 1.11.2 升级保留在主干，非本次根因修复） |
| v3.4.4（验证版，已删除） | 首次加入 POC `TrackOutput` 修正层 | 用户日志中**没有出现「启用 POC 时间戳修正」日志** → 说明修正层根本没触发 |
| v3.4.5（正式修复） | 定位 `Mp4Extractor` 输出 Annex-B 导致 POC 解析失败 + 加强首帧自检测 | 真机播放恢复正常、用户确认不卡 |

### 3.4.4 未触发的技术原因与测试教训

1. **`Mp4Extractor` 会改写 NAL 分隔格式**：`Mp4Extractor` 源码明确写着
   *“NAL units are length delimited, but the decoder requires start code delimited units. Loop until we've written the sample to the track output, replacing length delimiters with start codes”*。
   因此 `TrackOutput` 收到的是 **Annex-B 起始码（`00 00 00 01` / `00 00 01`）**，不是 MP4 原始文件的 4 字节大端长度前缀（AVCC）。3.4.4 按 AVCC 长度解析，把起始码 `00 00 00 01` 读成长度 `1`，`nalBytes = 1 < 6` 直接返回 `null`，导致除首帧碰巧字节对齐外全部解析失败。
2. **单测两层失误导致误通过**：
   - 单元测试直接喂给 `VideoPocFixTrackOutput` 原始 AVCC 字节，绕过了 `Mp4Extractor` 的格式转换；
   - 端到端断言把 `pocs`（解析失败全是 `-1`）排序，全相等的 key 排序不改变原数组顺序，而原容器 `timeUs` 本身递增，造成断言空转通过。
   - 修正：fixture 样本转为 Annex-B；端到端测试改走生产 `Mp4PocFixExtractorsFactory` + `sniff` 路径，强制断言**每组 POC ≥ 0 且互不相同**后再断言视觉顺序 `timeUs` 严格递增。
3. **`Mp4Extractor.seek(position, timeUs)` 的 `position == 0` 陷阱**：`position == 0` 会重置并从头重新解析 `moov`；ExoPlayer 真正 seek 传的是 `SeekMap.getSeekPoints(timeUs).first.position`（文件内样本字节偏移，非 0），并在下一次 `read` 返回 `RESULT_SEEK` 由上层跳转 `DataSource` 位置。端到端测试最初误传 `position = 0` 导致在 mdat 中间按 box 解析抛 EOF，已按 `SeekPoint` 真实语义测试。
4. **工作流 token 限制**：本仓库 `gh` 登录 token 无 `workflow` scope，向 `.github/workflows/**` 写改动的 Git Trees API 调用会返回 404，因此本次 CI workflow 文件未修改。

---

## 4. 最终修复方案

### 4.1 总体思路与接入位置

不修改码流、不做软件解码，只在 **MP4 解封装样本交给解码器（`TrackOutput`）之前修正每个样本的 `timeUs`**，用码流 slice 自带的 POC 补回缺失的 `ctts` 表：

```
Mp4Extractor → VideoPocFixTrackOutput（解析 slice POC，按 POC 还原显示 PTS）→ 原 TrackOutput（SampleQueue）→ MediaCodec
```

接入位置：`app/src/main/java/com/davplayer/app/VideoDetailActivity.kt` 的 `createPlayer`：

```kotlin
.setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, Mp4PocFixExtractorsFactory()))
```

核心实现全部位于 `app/src/main/java/com/davplayer/app/Mp4PocTimestampFix.kt`。

### 4.2 组件职责

| 类 / 对象 | 职责 |
|---|---|
| `Mp4PocFixExtractorsFactory` | 包装内部 `DefaultExtractorsFactory`，透传所有配置 setter；覆写 `createExtractors()` 与 `createExtractors(Uri, Map)`（`BundledExtractorsAdapter` 实际调用后者）；只把数组中的 `Mp4Extractor` 实例替换为 `Mp4PocFixExtractor`，其余 extractor 原样保留 |
| `Mp4PocFixExtractor` | 实现 `Extractor` 并委托给被包装的 `Mp4Extractor`（`sniff` / `init` / `read` / `seek` / `release`）；包装 `ExtractorOutput.track` 仅给 `C.TRACK_TYPE_VIDEO` 挂 `VideoPocFixTrackOutput`；`seek` 时先调用所有视频 fixer 的 `onSeek()` 再委托；`SeekMap` 原样透传 |
| `VideoPocFixTrackOutput` | 实现 `TrackOutput`：字节原样转发并累计当前样本字节到受限缓冲；`format` 解析 SPS 的 POC 参数（仅 `video/avc` 且 `pic_order_cnt_type == 0 && frame_mbs_only_flag == 1` 激活）；`sampleMetadata` 解析 POC、自检测并按公式改写 `timeUs` |
| `H264SpsPocParser` / `RbspBitReader` | 去除 emulation-prevention（`00 00 03`）后按 Exp-Golomb 解析 SPS（含 High Profile `seq_scaling_list` 跳过、POC 字段、帧场标志），提取 `frameNumBits`、`pocLsbBits`、`maxPicOrderCntLsb` |
| `H264PocState` | 按 H.264 规范 8.2.1.1 计算每个样本的 `PicOrderCnt`（POC Type 0）：支持 Annex-B（优先）与 AVCC 4 字节长度（回退）切分 NAL，取第一个 slice NAL（`nal_unit_type` 1 或 5）的 slice header |

### 4.3 POC Type 0 计算（H.264 规范 8.2.1.1）

对 `pic_order_cnt_type == 0` 且逐行帧（`frame_mbs_only_flag == 1`）：

1. 解析 slice header 至 `pic_order_cnt_lsb` 所需的字段顺序：
   `first_mb_in_slice (ue)` → `slice_type (ue)` → `pic_parameter_set_id (ue)` → `frame_num (u[v])` →（若 IDR：`idr_pic_id (ue)`）→ `pic_order_cnt_lsb (u[v])`。
2. 维护 `prevPicOrderCntMsb` / `prevPicOrderCntLsb`：
   - IDR：`PicOrderCntMsb = 0`，且先把 `prevMsb/prevLsb` 清零；
   - 非 IDR 按 `lsb` 与 `prevLsb` 的环绕差（阈值 `MaxPicOrderCntLsb / 2`）决定 `Msb` 加/减/不变 `MaxPicOrderCntLsb`；
   - `POC = PicOrderCntMsb + pic_order_cnt_lsb`；
   - 仅当 **IDR 或参考 slice（`nal_ref_idc != 0`）** 时更新 `prevLsb/prevMsb`（非参考 B 帧不更新参考基准）。

对本样本全片 128,404 个样本离线核验：分片无遗漏，646 个 IDR 组**全部**满足「组首为 IDR 且 `POC` 为 0」「组内 `POC/2` 恰好是 `0..n-1` 的排列」「相邻组容器时间区间首尾相接」。

### 4.4 时间戳修正公式与不变量

对每个视频样本，设当前 GOP 组的帧时长估计为 `groupFrameDurUs`（常数，正数）：

```
groupAnchorTimeUs = 组锚点容器 timeUs - (idrRank * groupFrameDurUs)
correctedTimeUs   = groupAnchorTimeUs + (poc / 2) * groupFrameDurUs
```

其中 `rank = POC / 2`（逐行 Type 0 的 `POC` 每帧递增 2）。

该公式具有三个关键数学性质：

1. **显示顺序严格单调**：`correctedTimeUs` 是关于 `POC` 的严格递增线性函数（`groupFrameDurUs` 在组内固定且 `> 0`）。解码器按显示顺序（POC 顺序）输出帧并携带我们喂入的输入时间戳时，输出时间戳必然**严格递增**。
2. **不改变全局时间轴**：组锚点在 IDR 处对齐（`groupAnchor = timeUs - rank(IDR) × groupFrameDurUs`，IDR 本身 `POC/2` 对应 rank，修正值恰好等于其原容器 `timeUs`）；每组时间槽集合与原容器槽集合相同，组间首尾相接。因此**总时长、`SeekMap`、seek 目标计算以及整体音画同步偏移完全不变**，只在 GOP 组内把槽位还给正确的视觉帧。
3. **字节流与 flags 原样转发**：样本数据、NAL 起始码格式、`sampleMetadata` 的 `flags` / `size` / `offset` / `cryptoData` 都不改动，解码器收到的是完全正常的媒体流。

`frameDurUs` 的估计（v2 重构后）：不再使用易被正常 `ctts` PTS 跳变或偶发抖动污染的 `0.8/0.2` EMA，而是维护最近 `15` 个有效 `stts` 解码步长（`1ms..500ms`）的环形窗口，取**中位数**作为帧时长（未积累样本前优先使用 `format.frameRate`，最后回退 `33_366.67`）。开启修正瞬间立即用当前中位数回溯重算首组 `groupFrameDurUs` 与锚点，避免 60fps 首组被按 30fps 拉长近 2 倍。

### 4.5 自检测重构（修复 Issue #9 P0 误伤）与跨 seek 处理

> **勘误（v3.4.5 旧结论作废）**：v3.4.5 曾声称旧规则 A/B「对正常 `ctts` 文件不会误触发」，该结论**不成立**。旧规则 A 未排除 IDR 处的 POC 归零，会在第 2 个 IDR 处误开（波及带 `ctts` 的 B 帧视频与纯 IPPP 视频）；旧规则 B + 冻结 30fps 初始值会在 60fps 首帧、24/25fps 第 5–6 帧误开，且正常 B 帧 PTS 跳变会污染 EMA。

重构后的 `VideoPocFixTrackOutput` 采用三态非对称自检测状态机（`UNDECIDED` → `PASSTHROUGH_VALID` / `FIX_MISSING_CTTS`）：

- **判正常（一票否决锁存 `PASSTHROUGH_VALID`）**：未 `onSeek()` 的连续样本中，一旦出现容器 `timeUs < lastIncomingTimeUs`（PTS 倒退），说明容器存在有效 `ctts`。立即锁存 `PASSTHROUGH_VALID`、刷出暂存样本、释放全部缓冲，后续全片**零拷贝直通**。
  - 注意：不能用「POC 与 `timeUs` 同向」作为正常锁存信号，因为缺 `ctts` 坏文件在解码顺序中同样存在大量同向非 IDR 帧对（如 `2→6`、`6→16`）。
- **判坏（开启 `FIX_MISSING_CTTS`）**：仅当同一 GOP 内相邻**非 IDR / 非关键帧**样本满足 `slice.poc < prevNonIdrPoc && timeUs > prevNonIdrTimeUs` 时开启（遇到 IDR 或 `C.BUFFER_FLAG_KEY_FRAME` 重置上一非 IDR 记录，兼容 Open-GOP）。已废弃旧规则 B。
- **冷启动零漏改（有界单样本暂存）**：仅在 `UNDECIDED`（前 16 个样本窗口）且发生 POC 前跳（说明后方存在 B 帧重排）时暂存最多 1 个样本；一旦判定、遇到 `RESULT_END_OF_INPUT`、`format()` 变化、加密样本（`cryptoData != null`）或超出 8MB 上限时立即刷出并切回直通。纯 IPPP 不发生 POC 跳跃，全程零延迟。
- **动态 `pocStep` 与 Annex-B SPS 查找**：默认 `pocStep = 2`，遇奇数 POC 自动切为 `1` 并重算锚点（避免非 2 步长编码器出现重复时间戳）；`findSpsInInitData` 先跳过 Annex-B 起始码再判断 NAL 类型 `== 7`。
- **其他稳态与契约修复**：仅在需要解析 POC 时读取样本前 64KB（超过后零拷贝直通）；`readPoc()` 遇到 slice NAL 后仅扫描前 96 字节；最小 slice NAL 长度放宽至 3 字节以兼容极小 skip slice；补齐 `DataReader` EOF 契约与 `RbspBitReader` 去防竞争字节越界保护。

`onSeek()`（由 `Mp4PocFixExtractor.seek` 调用）丢弃暂存样本并重置：
`prevNonIdrPoc`、`prevNonIdrTimeUs`、`prevPocInGop`、`lastIncomingTimeUs`、`groupAnchorTimeUs`、`groupAnchorSampleTimeUs`、`groupAnchorSamplePoc`、`headerPeekLen` 以及 `H264PocState` 的 `prevLsb/prevMsb`；**保留判定状态 `mode`、`pocStep` 与 `stts` 中位数窗口**。
因此 seek 到任意关键帧后，从第一个 IDR 起所有样本都按新锚点修正（或继续零拷贝直通）。

修正开启时写一条应用内日志，便于现场核查：

```
[CODEC] MP4 B 帧缺少单调显示 PTS（疑似无 ctts），启用 POC 时间戳修正 (frameDurUs=..., pocStep=...)
```

---

## 5. 验证方法与测试

### 5.1 测试文件

- 主实现：`app/src/main/java/com/davplayer/app/Mp4PocTimestampFix.kt`
- 单元/集成测试：`app/src/test/java/com/davplayer/app/Mp4PocTimestampFixTest.kt`
- 测试用 `Uri` 工厂：`app/src/test/java/android/net/FakeUriFactory.kt`
  （`Uri` 构造器是 package-private，放在 `android.net` 包下可直接子类化；规避 mockable `android.jar` 中 `Uri.EMPTY` 为 `null` 导致 `DefaultExtractorsFactory` NPE）
- 测试向量资源：`app/src/test/resources/avc_poc_samples.bin`（约 217KB，含真实 SPS/PPS 与前 16 个完整样本，运行时转为 Annex-B）
- `app/build.gradle.kts` 中配置了 `testImplementation("junit:junit:4.13.2")` 和 `testOptions.unitTests.isReturnDefaultValues = true`（避免 `android.util.Log` 等桩方法在本地 JVM 抛异常）；`@BeforeClass` 通过反射 `Unsafe` 给 `android.os.Build.FINGERPRINT` / `SDK_INT` 赋初值（规避 Media3 `ParsableByteArray` 测试环境检测对 `Build.FINGERPRINT` 为 null 时的 NPE）。

### 5.2 测试内容与防空转设计

共 11 个测试方法（含 1 个需本地样本环境变量的端到端测试）：

1. `spsParserExtractsPocParameters`：验证 SPS POC 参数解析（`log2_max_poc_lsb_minus4 = 2` 等）。
2. `slicePocParserMatchesExpectedSequence`：对 Annex-B fixture 样本验证 POC 序列精确等于 `[0, 8, 4, 2, 6, 16, 12, 10, 14, 24, 20, 18, 22, 32, 28, 26]`。
3. `normalCttsTimestampsPassThroughUnchangedAndBytesIntact`：正常 `ctts` 时间戳输入时未开启修正且锁存 `PASSTHROUGH_VALID`，输出 `timeUs` 与输入完全一致，SHA-256 证明字节流 0 改动。
4. `normalCttsMultiGopPassesThroughUnchangedAcrossFramerates`：3 个完整闭合 GOP × **30 / 60 / 25 / 24fps** 正常 `ctts` B 帧，断言全部锁存直通、时间戳与字节完全不变。
5. `normalPureIpppMultiGopCfrAndVfrNeverTriggersFix`：3 个 GOP × 16 帧纯 IPPP（**60fps CFR** 与 **20–60ms VFR**），断言永不误触发、时间戳与字节完全不变。
6. `brokenMissingCttsFixesSeekedGroupsMonotonicallyInVisualOrder`：缺陷时间戳下自检测开启、字节完整，`onSeek()` 后整组视觉顺序（按期望 POC 排序）`timeUs` 严格递增。
7. `brokenMissingCttsMultiGopFixesAllFrameratesWithoutCrossGopOverlap`：3 个完整闭合 GOP × **60 / 24 / 25 / 29.97fps** 坏文件，断言含冷启动首组在内每组视觉顺序严格递增且**跨 GOP 首尾无重叠**。
8. `brokenMissingCttsOddPocStepFixesWithoutDuplicateTimestamps`：合成 `pocStep = 1` 坏文件，断言自动适配步长、无重复时间戳且跨 GOP 无重叠。
9. `undecidedPendingSampleFlushesOnEndOfInput`：验证冷启动暂存样本在 EOF 时完整刷出且字节无损。
10. `annexBInitDataWithPpsBeforeSpsStillParsesSps`：验证 PPS 在前且带 Annex-B 起始码的 `initializationData` 仍正确定位 SPS 并修正。
11. `endToEndRealMp4ExtractorProducesMonotonicVisualTimestampsAndExactSizes`（集成测试）：
    - 直接通过**生产 `Mp4PocFixExtractorsFactory` + `sniff` 选择 extractor** 包装真实 `Mp4Extractor`；
    - 在本机原 MP4 文件上从 0 分钟播放，并通过 `SeekMap.getSeekPoints(timeUs).first.position` 真实 seek 到 **30 分钟、66 分钟**（同一 extractor 实例连续 `seek`）；
    - 对每个完整 GOP 断言：所有样本 POC ≥ 0、组内 POC 数量 == 去重后数量（互不相同，**杜绝 `-1` 全等导致的空转断言**）、按 POC 排序后的 `timeUs` 严格递增且相邻完整 GOP 互不重叠；同时验证所有样本实际转发字节数与 `sampleMetadata` 的 `size` 完全一致（`mismatchedSizeCount == 0`）。

### 5.3 运行命令

CI / 无原始样本环境（集成测试通过 JUnit `Assume.assumeTrue` 自动跳过，其余 4 个自包含测试执行）：

```bash
./gradlew :app:testDebugUnitTest
```

本地包含真实文件端到端测试（环境变量 `POC_TEST_MP4` 指向目标 MP4 路径）：

```bash
# Windows Git Bash
POC_TEST_MP4="D:/download/xxx.mp4" ./gradlew :app:testDebugUnitTest
```

另外本地已通过 `:app:assembleRelease`（含 `lintVitalRelease`）以及 CI 签名构建与证书校验。

---

## 6. 线上验证检查点

在真机升级 v3.4.5 后播放问题文件并导出运行日志（`我的` → `查看日志` → `导出`）：

1. `init mode=...` 行正常打印；
2. 首次播放/切模式启动后不久出现：
   `[CODEC] MP4 B 帧缺少单调显示 PTS（疑似无 ctts），启用 POC 时间戳修正`
3. 稳定播放期间不再周期出现 `DROP dropped=50 in ...`（冷启动、seek、切换解码模式瞬间的零星丢帧属正常过渡）。

真机（HONOR MAG-AN00 / Android 17）已由用户确认 **v3.4.5 播放恢复正常**。

---

## 7. 已知边界与后续可选改进

- **支持的 POC 类型范围**：当前只在 SPS `pic_order_cnt_type == 0` 且 `frame_mbs_only_flag == 1`（逐行帧、非隔行 Type 0 POC，最常见格式）下启用修正。其他 POC 类型（Type 1 / Type 2）或隔行扫描文件 `pocState` 保持 `null`，原样透传容器时间戳（行为与未加本功能前一致，不会引入新错误；若后续遇到这类坏封装再扩展对应规范分支）。
- **容器范围**：只包装 `Mp4Extractor`（非分片 MP4，WebDAV 渐进式播放走的正是它）；`FragmentedMp4Extractor`（fMP4 / DASH 分片）未包装。
- **iOS 端说明**：MobileVLCKit 播放 MP4 默认走 VLC 自有 MP4 demuxer 且 H.264 默认优先 VideoToolbox 硬解，未经 iOS 真机实测坏文件前不能假定「天然不受影响」。
- **资源与开销**：
  - 解码器/渲染/网络零额外请求；
  - 正常视频在锁存 `PASSTHROUGH_VALID` 后立即释放全部缓冲，稳态**零拷贝直通**；
  - 修正态（`FIX_MISSING_CTTS`）仅拷贝样本前 64KB 用于查找 slice NAL，且找到 slice NAL 后仅扫描前 96 字节；冷启动暂存仅限判定窗口内且上限 8MB（最多暂存 1 个 POC 跳跃样本）；
  - 测试验证用的 `(poc, timeUs)` 列表记录默认关闭（`recordForTest = false`），线上无额外对象分配。
- **文件本身的根治建议**：这是上游封装工具写坏 `ctts` 导致的问题。如果需要让文件在其他播放器上也正常硬解，可以用能按解码器重排时间戳正确生成 `ctts` 的工具重新封装/转码。注意：**简单 `ffmpeg -i in.mp4 -c copy out.mp4` 通常修不好**（流拷贝沿用解封装读到的错误 PTS/DTS），不能靠纯 `-c copy` 直接补表。App 内已做自动兼容，用户无需手动处理文件。
