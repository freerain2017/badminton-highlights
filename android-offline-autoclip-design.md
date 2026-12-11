# 原生 Android 离线羽毛球视频自动剪辑 App — 技术方案

> 版本：v2.5 · 日期：2026-12-10（新增 §12 发布与分发；工程结构补 `scripts/`）
> 目标：完全离线运行的原生 Android App，从本地大视频中自动识别并保留羽毛球「打球中」片段，合并导出成片。
> **工程约束：本项目遵循 TDD（测试驱动开发）。所有实现必须先写失败测试，再写实现至通过，最后重构。详见 §9。**

---

## 1. 背景与目标

### 1.1 现有资产

工作区 `huji-analysis/` 已有一套经过验证的 Python 算法流水线（来自 hhoao/huji 项目），本方案的核心策略是**移植而非重做**：

| 现有文件 | 职责 | Android 对应模块 |
|---|---|---|
| `large_model_service.py` | ncnn 分类推理、图像预处理 | `native/NcnnClassifier` (JNI) |
| `frame_action_predictor.py` | 按 6fps 抽帧并逐帧预测 | `data/FrameExtractor` + `domain/ActionPredictor` |
| `auto_clipper.py` | 流水线编排、缓存、FFmpeg 裁剪合并 | `worker/ClipEngine` |
| `action_segment_detector.py` | 2s 滑窗判定回合 | `domain/SegmentDetector` |
| `badminton_action_segment_detector.py` | 羽毛球专属片段规则 | `domain/BadmintonSegmentDetector` |
| `badminton_auto_clipper.py` | 单打/双打模型选择、剪辑参数 | `domain/ClipConfig` |
| `autoclip_constant.py` | 数据模型、动作类型、映射表 | `domain/model/` |
| `application.yml` | 模型路径配置 | `assets/ncnn_models/` + 构建配置 |

动作类别（3 类）：`PLAY_BALL(1) / PICK_BALL(2) / TRANSITION(3)`，与 ncnn 羽毛球模型 `metadata.yaml` 的 `names` 一一对应（`0: pickball / 1: playball / 2: transition`）。其中 `PLAY_BALL` 即需要保留的「打球部分」。`value` 编号沿用 Python 参考实现中同名类别的数值，不等于模型输出下标。

### 1.2 目标

- **完全离线**：模型、推理、剪辑全部在设备端，飞行模式下可用。
- **大视频友好**：数 GB / 数十分钟视频不 OOM、可中断可恢复。
- **结果一致**：与现有 Python 服务端在相同输入上得到一致的片段边界。
- **单/双打切换**：对应已有的 `badminton_singles` / `badminton_doubles` 两个模型。

### 1.3 非目标（首版明确不做）

- 逐帧自由剪辑、滤镜、文字、转场特效。
- 云端同步、账号体系、自动上传。
- 音频单独处理（音频随视频流一起搬运）。

---

## 2. 总体架构

```
┌──────────────────────────────────────────────────────────┐
│ UI 层 (Compose)                                          │
│  VideoPickerScreen · TimelineScreen · ProgressScreen     │
└───────────────────┬──────────────────────────────────────┘
                    │ StateFlow<ClipUiState>
┌───────────────────▼──────────────────────────────────────┐
│ 应用层 (Foreground Service + UseCase)                    │
│  ClipEngine: 编排抽帧/推理/检测/导出，进度与取消           │
└───────┬──────────────┬──────────────┬────────────────────┘
        │              │              │
┌───────▼──────┐ ┌─────▼──────┐ ┌─────▼──────────┐
│ data 层      │ │ domain 层  │ │ native 层      │
│ SAF 导入     │ │ 滑窗检测   │ │ ncnn JNI       │
│ 分块抽帧     │ │ 剪辑参数   │ │ 预处理+分类    │
│ 缓存/清理    │ │ 数据模型   │ │ 模型文件       │
│ MediaStore   │ │            │ │                │
└──────────────┘ └────────────┘ └────────────────┘
                    │
            ┌───────▼────────┐
            │ Media3          │
            │ Transformer 导出│
            └────────────────┘
```

### 2.1 六阶段流水线

1. **选视频** — SAF `OpenDocument`，拿到 `content://` URI，无需存储权限。
2. **分块抽帧** — 按 120s 切块，每块以 6fps 抽帧，**保持原分辨率**（见 §4.2）。
3. **ncnn 分类** — 逐帧分类，输出 `PredictedFrameInfo(actionType, seconds)`。
4. **滑窗检测** — 2s 窗口内 ≥6 个 `PLAY_BALL` 点判为一个回合，前后预留、去回放。
5. **裁剪拼接** — Media3 Transformer 用一个 `Composition` 一次导出。
6. **保存成片** — 写入 MediaStore，系统图库可见、可分享。

---

## 3. 关键算法参数（从现有代码提取，必须保持一致）

| 参数 | 值 | 来源 |
|---|---|---|
| 分块时长 | 120 s | `auto_clipper.py: segment_duration=120` |
| 抽帧频率 | 6 帧/秒 | `per_second_frames=6` |
| 分类输入尺寸 | 640 × 640 | `large_model_service.py: INPUT_SIZE` |
| 滑窗时间窗 | 2.0 s | `badminton_action_segment_detector.py: SegmentDetectorConfig(2.0, 6)` |
| 滑窗最小帧数 | 6 | `badminton_action_segment_detector.py: SegmentDetectorConfig(2.0, 6)` |
| 预留开头 | 可配置（后端默认） | `reserve_time_before_single_round` |
| 预留结尾 | 可配置（后端默认） | `reserve_time_after_single_round` |
| 单回合最小时长 | 2 s（默认） | `minimum_duration_single_round` |
| 精彩球最小时长 | 10 s（默认） | `minimum_duration_great_ball` |
| 回合间最小间隔 | 0.5 s | `auto_clipper.py` 中 `start_seconds + 0.5` |
| 去回放 | 可配置 | `is_ignore_playback` / `remove_replay` |
| 推理线程 | 1（Python 侧）；Android 建议 2~4 | `net.opt.num_threads = 1` |
| Vulkan | 关闭 | `net.opt.use_vulkan_compute = False` |

> 注意：Python 侧因多进程并行而给每个 net 设 1 线程；Android 端无多进程，应改为 2~4 线程以利用大核，但**必须重新做 parity 验证**（多线程可能改变浮点归约顺序）。

---

## 4. 模块详细设计

### 4.1 视频导入（SAF）

- 使用 `ActivityResultContracts.OpenDocument()`，`mimeType = "video/*"`，拿到 `content://` URI。
- 通过 `ContentResolver` 打开 `FileDescriptor`，**不要假设有真实路径**。
- 元数据：
  - `MediaMetadataRetriever` 取 `METADATA_KEY_DURATION`、宽高、旋转角（已实现 `MediaMetadataVideoDurationReader`，经 `VideoDurationReader` 接口注入 ViewModel，替换原硬编码 60 秒）。
  - 需要 codec / bitrate / 是否 VFR 时，用 `MediaExtractor` 读 `MediaFormat`。
- URI 持久化：`ContentResolver.takePersistableUriPermission()`，配合缓存键使用。

#### 4.1.1 主页视频信息卡片（已实现）

选完视频立即在主页展示封面与基本信息，**直接读 `content://` URI，不拷贝整个文件**（大视频秒开）：

- `domain/VideoInfo`：纯数据（文件名、时长、原始宽高、旋转角、可选帧率/码率/大小）+ `displayWidth/displayHeight`（旋转 90/270 时宽高互换）+ `VideoInfoReader` 接口。
- `data/MediaMetadataVideoInfoReader`：`MediaMetadataRetriever` 读元数据；`content://` 的文件名与大小走 `ContentResolver`（`OpenableColumns`），本地路径走 `File`；帧率由 `VIDEO_FRAME_COUNT / duration` 推算。
- `data/MediaMetadataVideoThumbnailLoader`：取 1 秒处帧（避开黑场首帧）失败回落首帧，按 `maxWidth`（默认 640）等比缩小。
- `ui/VideoInfoFormat`（纯逻辑，JVM 可测）+ `ui/VideoInfoCard`：封面 + 文件名 + 时长/分辨率/帧率/码率/大小三列网格；横屏封面 `Crop` 铺满、竖屏 `Fit` 保留全画面；卡片在 Idle/Processing/Result 全状态常驻，主页改为可滚动。

#### 4.1.2 结果页「生成视频」卡片（已实现）

处理完成后在结果页展示**成片**的封面与基本信息，复用 `VideoInfoCard`：

- `ExportResult` 增加 `outputUri`；`UiState.Result` 增加 `outputUri`；`ClipJobRunner` 在导出成功后透传（无片段未导出时为 `null`）。
- `MainActivity` 在结果态用 `LaunchedEffect(state)` 异步读成片（MediaStore `content://` URI）的 `VideoInfo` 与封面，状态变化时重置。
- 结果页在页面顶部（统计卡之前）渲染「生成视频」标题 + 卡片（封面 testTag 为 `outputVideoCover`，与原视频卡片区分）。
- 导出未发生（0 片段）或保存失败时不渲染该卡片。

### 4.2 分块抽帧

**为何分块**：Python 侧注释已说明——先把整段视频压成 640 宽再 CenterCrop 会导致检出大幅下降；必须在**原分辨率**抽帧，由 `preprocess_image` 负责 Resize+Crop。分块 120s 是为了控制临时文件与内存。

**当前实现（parity 优先）**：`data/MediaCodecFrameExtractor.kt` 用 `MediaExtractor + MediaCodec` 按目标 fps 解码并写 JPEG 到 `cacheDir/pipeline/chunk_{i}/`；该块预测缓存落盘成功后，`ClipEngine` 通过 `PipelineCleanup.discardFrameChunk(i)` 删除整块目录。单块 120s / 720 帧、约 20~30MB 临时空间，瞬时只保留一块。FFmpegKit 已退役（见 §4.5），不再作为依赖。所有临时路径由 `data/FilePipelineWorkspace.kt` 统一生成与清理。

**进阶实现（可选优化）**：硬解到 `Surface` → `Bitmap` → 直接送 JNI，省掉 JPEG 落盘。代价是时间戳对齐与 VFR 处理复杂，建议 M4 再做。

**时间戳对齐**：第 `i` 块的第 `j` 帧时间戳 = `chunkStartSec + j / 6`，与 Python `predict_frames` 的 `current_second += 1/per_second_frames` 完全一致。

### 4.3 预处理与 ncnn 推理（JNI）

**预处理（逐位对齐 Python `preprocess_image`）**：

1. JPEG 解码为 RGB（`libjpeg-turbo` 或 `stb_image`）。
2. 若 `w < h`：`newW=640, newH=int(640*h/w)`；否则 `newW=int(640*w/h), newH=640`。
3. BILINEAR resize 到 `(newW, newH)`。
4. CenterCrop：`xOff=(newW-640)/2, yOff=(newH-640)/2`，取 640×640。
5. 每通道 `/255.0`，转 CHW 布局。
6. 填入 `ncnn::Mat(640, 640, 3)`。

**推理**：

```cpp
ncnn::Net net;
net.opt.use_vulkan_compute = false;   // 与 Python parity 脚本一致
net.opt.num_threads = 2;              // Android 端调优值
net.load_param(paramPath);
net.load_model(binPath);
auto ex = net.create_extractor();
ex.input("in0", in);
ncnn::Mat out;
ex.extract("out0", out);
float* logits = (float*)out.data;
int idx = std::max_element(logits, logits + out.c);
```

- 类别名从 `metadata.yaml` 的 `names` 映射到 `ActionType`（羽毛球映射表见 `autoclip_constant.py: badminton_classes_mapping`）。
- 模型文件放 `assets/ncnn_models/{singles,doubles}/`，首次启动复制到 `filesDir/ncnn_models/`（ncnn 需要真实文件路径）。
- `ncnn::Mat` 内存必须在 `extract` 之后才能释放，JNI 层注意生命周期。

### 4.3.1 模型文件实测结果（2026-12-05 已下载并校验）

模型三件套已从上游 `hhoao/huji` 仓库 `huji-app/assets/models/badminton/{singles,doubles}/` 下载至工作区 `assets/ncnn_models/badminton/{singles,doubles}/`。4 个文件的 git blob sha 与上游逐一完全一致：

| 文件 | 大小 | git blob sha |
|---|---:|---|
| `singles/model.ncnn.param` | 9,862 B | `9cc8ba57e08751cdaa43f330b7e82e8efbdeea93` |
| `singles/model.ncnn.bin` | 6,119,628 B | `086e78d8ffc3032fa5490b114790f5f1d5afd2c8` |
| `doubles/model.ncnn.param` | 9,862 B | `9cc8ba57e08751cdaa43f330b7e82e8efbdeea93` |
| `doubles/model.ncnn.bin` | 6,119,628 B | `f436d47b99d8560f3d917fc694528d6ac51f155a` |

- **输入输出节点**：param 首层 `Input in0`，末层 `Softmax softmax_76 → out0`，与 `large_model_service.py` 的 `ex.input("in0")` / `ex.extract("out0")` 完全一致。`imgsz: [640, 640]` 一致。
- **单打/双打**：param 完全相同（结构一致），bin 不同（权重独立训练），模型切换有实际意义。
- **类别映射（重要）**：`metadata.yaml` 定义 **3 类**：`0: pickball / 1: playball / 2: transition`；Android 领域层与 Python 参考实现的 `ActionType` 都已收敛为对应的 3 类（已移除 `FIRE_BALL` 与 `PLAYBACK`，乒乓球流水线代码一并删除）。**两端都必须按 `metadata.yaml` 的 `names` 做字符串映射，禁止按整数下标直转 `ActionType`**——模型下标 0 是 `pickball`，而 `ActionType.PICK_BALL.value == 2`。Python 侧 `NcnnModelPredictor.predict` 正是用 `names[argmax]` 取类别名再查 `classes_mapping`，Android 侧照此实现。
- **回放不是动作类别**：羽毛球模型不输出回放帧，`removeReplay` 在羽毛球场景下无实际作用（Python 侧 `_pre_process` 也是直通）。§5 数据模型保留该字段仅为兼容服务端配置。
- **输出是概率不是裸 logits**：末层为 Softmax，`out0` 是归一化概率。parity 测试仍用 `argmax` + 数值比对，但容差含义是概率差 1e-4，不是 logits 差。
- **许可证风险（需决策）**：仓库 LICENSE 为 **AGPL-3.0**，模型 `metadata.yaml` 也声明 `license: AGPL-3.0 License (Ultralytics)`。若 App 打包该模型并对外分发，将触发 AGPL 的开源义务（包括网络交互场景的源码提供要求）。个人本地使用不受影响；计划上架或分发前需明确合规策略。

**最大风险**：PIL BILINEAR 与 Android 侧 resize 的舍入差异会导致边界帧分类翻转。缓解措施：
- 写 golden 测试：同一批 JPEG 分别走 Python 与 Android，比对 `argmax` 与 logits（容差 1e-4）。
- 更彻底的方案：把 Resize+Crop+归一化**固化进 ncnn 计算图**，两端共用同一份算子实现，从根上消除差异。

### 4.4 片段检测（纯 Kotlin 移植）

直接翻译 `ActionSegmentDetector._detect_continuous_classifier`：

```
输入: List<PredictedFrameInfo>
1. 过滤 actionType == PLAY_BALL
2. deque 维护 2.0s 滑动窗口
3. 窗口内点数 >= 6 时，向后扩展至最长有效窗口，生成 SegmentInfo(start, end)
4. 跳过已处理点，继续
```

随后按 `BadmintonActionSegmentDetector` 规则：
- `is_ignore_playback=true` 时过滤回放段（现有羽毛球实现中 `_pre_process` 是直通的，回放过滤依赖类别映射本身不产生 `PLAY_BALL`）。
- 逐段构造剪辑区间：

```
start = max(max(playStart - reserveHeader, 0), lastEnd)
if (start - lastEnd < 0.5) start += 0.5
end   = playEnd + reserveTail
if (end < lastEnd) skip
if (end - start >= minimumDuration) 生成片段
lastEnd = end
```

> 移植时保留原代码的边界行为（含 deque 弹出时不递增 `start` 的细节），避免与服务端结果出现偏差；`reserveHeader/Tail` 会吸收这类边界误差。

### 4.5 导出（Media3 Transformer）

**主方案**：一个 `Composition` 包含所有片段，一次导出：

```kotlin
val items = segments.map { seg ->
    EditedMediaItem.Builder(
        MediaItem.Builder()
            .setUri(inputUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(seg.startMs)
                    .setEndPositionMs(seg.endMs)
                    .build())
            .build()
    ).build()
}
val composition = Composition.Builder(EditedMediaItemSequence(items)).build()
val transformer = Transformer.Builder(context)
    .addListener(listener)
    .build()
transformer.start(composition, outputPath)
```

- 所有片段来自同一源文件，编码格式一致，Transformer 大概率走 **transmux**（直接复制压缩样本，不重编码），速度接近文件拷贝。
- `experimentalSetTrimOptimizationEnabled(true)`：只重编码边界帧，其余复用，进一步加速。
- `experimentalSetMp4EditListTrimEnabled(true)`：最快，但编辑列表只是「隐藏」而非删除原数据，**分享前必须真实裁剪**，首版建议不开启。
- 进度：`Transformer.getProgress(ProgressHolder)`；取消：`transformer.cancel()`。

**抽帧方案变更（2026-12-05）**：FFmpegKit 已于 2026 年 7 月官方退役，历史版本从 Maven Central 与 GitHub Releases 全部下架（`com.arthenica:ffmpeg-kit-*` 解析 404）。因此改用 **Android 原生 `MediaExtractor + MediaCodec` 硬解抽帧**（`data/MediaCodecFrameExtractor.kt`），通过 `FrameExtractorAdapter` 接口隔离。优势：无第三方依赖、硬件加速、许可证更干净（不引入 FFmpeg 的 LGPL/GPL 义务）。领域层仍依赖 `domain.FrameExtractor` 纯契约，不受影响。

**导出备选（如需 FFmpeg 命令）**：

```
ffmpeg -ss <start> -i <input> -t <duration> -c copy -avoid_negative_ts make_zero <chunk_N.mp4>
ffmpeg -f concat -safe 0 -i <list.txt> -c copy <merged.mp4>
```

`-c copy` 直切会对齐关键帧，短片里误差可被 `reserveHeader/Tail` 吸收，但长视频多段会累积（112 段实测多出约 309s），**本项目不采用**。必须重编码精确裁剪（`-c:v libx264 -preset veryfast -crf 23`），残留差值约每段 1/30s 帧边界取整。若需命令行能力，可自行用 NDK 编译 FFmpeg（系统已有 ffmpeg 源码工具链经验）。

### 4.6 缓存与断点续跑

沿用 Python 侧 `_cache_predict_infos` 的设计，当前实现是行文本格式（不是 JSON）：

```
V1
C=0,1
P=PLAY_BALL|12.500000
...
```

- 缓存目录：`cacheDir/pipeline/cache/`，文件名是 key 的 SHA-256 + `.cache`（`FileCacheStorage`）。
- 当前 key 是**输入副本的绝对路径**；副本文件名由 `sha256(uri + size)` 生成且稳定，重复选择同一视频会复用副本和缓存。`PredictionCache.keyFor(path, size, mtime, model, fps)` 已提供完整参数，但尚未接入流水线；模型切换目前靠 `ClipJobRunner.setMatchType()` 清理上一个视频的缓存失效（`ClipViewModel` 有同样逻辑，但仅测试使用）。
- 按块写入，每完成一块追加 `completedChunkIndices`；App 被杀或取消后从下一块继续。
- 输入副本是 SAF `content://` 的本地拷贝（`cacheDir/pipeline/input_<hash>.mp4`），因为 `MediaExtractor` 与 Media3 都需要真实路径；与缓存同属工作区，才能被 `sweepStale` 回收。

#### 4.6.1 临时文件清理策略

`PipelineCleanup` 是领域层契约，`data/FilePipelineWorkspace` 是唯一实现者，路径生成与删除不散落在 Activity / Engine / Extractor 中。

| 文件 | 保留区间 | 删除触发 | 失败 / 取消 |
|---|---|---|---|
| `pipeline/chunk_i/frame_*.jpg` | 仅本块推理期间 | `cache.save` 成功后 `discardFrameChunk(i)` | `discardAllFrames()` |
| `pipeline/cache/*.cache` | 跨进程保留 | 导出成功写入 MediaStore 后、`clearCache`、TTL 超限 | 保留，供断点续跑 |
| `pipeline/input_<hash>.mp4` | 整个任务期间 | 成功后 `discardInput(path)`、`sweepStale` TTL/数量上限 | 保留，供重试 |
| `pipeline/export.mp4` | 导出期间 | MediaStore 保存成功后 `discardExport()` | 删除残片 |

- `prepareRun()` 只删 `chunk_*` 与 `export.mp4`（必然无主），不动输入副本与预测缓存。Activity `onCreate` 检测到 `ClipJobCoordinator.jobActive` 时跳过清场，避免旋转重建删掉前台任务仍在写入的文件。
- `sweepStale(TTL=7 天, 输入副本上限=2)` 回收长期残留；时间显式注入，单测可重复验证。
- 取消必须真正中止任务：`ClipJobRunner.cancel()` 取消独立 Job，流水线的 `finally` 统一执行终态清理；仅设标志会导致清理与仍在运行的抽帧竞态。
- `MediaStoreSaver` 复制失败时删除 `IS_PENDING` 条目，避免留下不可见垃圾。

### 4.7 状态机与进度

```
IDLE → IMPORTING → EXTRACTING(i/N) → INFERENCING(i/N)
     → DETECTING → EXPORTING(p%) → DONE
     任意阶段 → FAILED / CANCELED
```

- `ClipEngine` 暴露 `StateFlow<ClipProgress>`，Compose 订阅。
- 前台服务常驻通知显示阶段、百分比、取消按钮。
- 取消时经 `ClipJobRunner.cancel()` 取消独立 Job，流水线在 `finally` 中删除所有 `chunk_*` 与 `export.mp4`，但保留输入副本和已完成块的预测缓存（见 §4.6.1）。

### 4.8 权限与存储

- Android 10+ 用 SAF + MediaStore，**无需** `READ/WRITE_EXTERNAL_STORAGE`。
- 前台服务需 `FOREGROUND_SERVICE` 权限；Android 14+ 需声明 `FOREGROUND_SERVICE_TYPE_DATA_SYNC` 或 `MEDIA_PROCESSING` 类型。
- 输出写入 `MediaStore.Video.Media`，`IS_PENDING=1` 写完置 0。
- 磁盘空间检查：输出按原片码率估算，不足时提前提示。

---

## 5. 核心数据模型（Kotlin 草案）

```kotlin
enum class ActionType(val value: Int) {
    PLAY_BALL(1), PICK_BALL(2), TRANSITION(3)
}

data class PredictedFrameInfo(
    val actionType: ActionType,
    val seconds: Double
)

data class SegmentInfo(
    val actionType: ActionType,
    val startSeconds: Double,
    val endSeconds: Double
)

enum class MatchType { SINGLES, DOUBLES }

data class ClipConfig(
    val matchType: MatchType = MatchType.SINGLES,
    val removeReplay: Boolean = false,
    val reserveHeaderSeconds: Double = 1.0,
    val reserveTailSeconds: Double = 1.0,
    val minimumDurationSingleRound: Double = 2.0,
    val minimumDurationGreatBall: Double = 10.0,
    val greatBallEditing: Boolean = false
)

data class ClipResult(
    val outputUri: Uri,
    val durationMs: Long,
    val sizeBytes: Long,
    val segments: List<SegmentInfo>
)

sealed interface ClipProgress {
    data object Idle : ClipProgress
    data class Extracting(val chunk: Int, val total: Int) : ClipProgress
    data class Inferencing(val chunk: Int, val total: Int, val frame: Int) : ClipProgress
    data object Detecting : ClipProgress
    data class Exporting(val percent: Int) : ClipProgress
    data class Done(val result: ClipResult) : ClipProgress
    data class Failed(val reason: Throwable) : ClipProgress
    data object Canceled : ClipProgress
}
```

---

## 6. 关键接口定义

```kotlin
// 原生推理
interface NcnnClassifier : AutoCloseable {
    fun loadModel(model: MatchType)
    fun classify(jpegPath: String): ActionType
}

// 抽帧
interface FrameExtractor {
    fun extractChunk(
        source: Uri,
        startSec: Long,
        durationSec: Long = 120,
        fps: Int = 6,
        outputDir: File
    ): List<Frame>   // Frame(index, timestampSec, file)
}

// 片段检测
interface SegmentDetector {
    fun detect(predictions: List<PredictedFrameInfo>, config: ClipConfig): List<SegmentInfo>
}

// 导出
interface VideoExporter {
    suspend fun export(
        source: Uri,
        segments: List<SegmentInfo>,
        output: Uri,
        onProgress: (Int) -> Unit
    ): ClipResult
    fun cancel()
}

// JNI
external fun nativeLoadModel(paramPath: String, binPath: String, numThreads: Int): Long
external fun nativeClassify(handle: Long, jpegPath: String): IntArray
external fun nativeRelease(handle: Long)
```

---

## 7. 工程结构与依赖

```
app/
├── src/main/
│   ├── java/.../badmintonclips/
│   │   ├── ui/            # Compose 页面与 ViewModel
│   │   ├── domain/        # 算法、模型、接口
│   │   ├── data/          # SAF、抽帧、缓存、临时文件工作区、MediaStore
│   │   ├── worker/        # 前台服务、ClipEngine
│   │   └── native/        # Kotlin 包装 + cpp/ncnn_bridge.cpp
│   ├── assets/ncnn_models/badminton/{singles,doubles}/   # 已下载的三件套（见 §4.3.1）
│   ├── res/
│   ├── AndroidManifest.xml
│   ├── test/            # JVM 单测：domain 纯逻辑，TDD 主战场
│   └── androidTest/     # Robolectric/Instrumentation：JNI parity、导出、UI
└── build.gradle.kts
scripts/                 # 发布流水线（构建→签名→上传→博客更新，见 §12）
├── release_publish.py
├── release_config.yaml          # 本地配置（不入库）
├── release_config.example.yaml  # 配置模板
└── test_release_publish.py      # 发布脚本单测（23 例）
```

主要依赖：

```kotlin
implementation("androidx.media3:media3-transformer:1.x")
implementation("androidx.media3:media3-exoplayer:1.x")
implementation("androidx.media3:media3-common:1.x")
implementation("androidx.lifecycle:lifecycle-service:2.x")
implementation("androidx.activity:activity-compose:1.x")
// 抽帧：MediaExtractor + MediaCodec（Android 原生，无第三方依赖）
// ncnn：通过 CMake + JNI 编译 AAR，或预编译 so
```

---

## 8. 大视频性能与稳定性策略

| 风险 | 应对 |
|---|---|
| 内存溢出 | 120s 分块、逐帧处理即释放、不持有全部 Bitmap；JNI 层及时释放 `ncnn::Mat` |
| 任务被系统杀掉 | 前台服务 + 分块预测缓存 + 恢复检查点 |
| 发热降频 | 推理线程限制 2~4；抽帧与推理串行，避免同时打满 CPU/GPU |
| 磁盘不足 | 开始前估算输出大小；临时目录用完即删；检测 `onLowMemory` |
| 长视频耗时 | 进度可视化、可取消、WiFi/充电提示（非阻塞） |
| VFR 视频 | 以时间戳而非帧序号对齐；`MediaFormat.KEY_FRAME_RATE` 仅作参考 |
| 旋转视频 | 抽帧时读取旋转矩阵，预处理前统一纠正，避免模型输入方向错误 |

---

## 9. TDD 工程规范（强制执行）

本项目遵循 **TDD（测试驱动开发）**：任何功能代码都必须由失败测试驱动产生。禁止「先写实现再补测试」。JNI、Media3 等难以直接单测的部分，通过接口抽象 + 假实现纳入同一循环。

### 9.1 测试栈

| 层级 | 框架 | 覆盖范围 |
|---|---|---|
| 本地 JVM 单测 | JUnit 5 + Truth / AssertK | 领域逻辑：滑窗检测、参数合并、缓存键、边界计算 |
| Android 单测 | Robolectric | 依赖 Android 框架的逻辑（Uri、MediaStore、SharedPreferences） |
| 协程 / Flow | Turbine + `runTest` | `ClipEngine` 状态机、进度流、取消语义 |
| JNI parity | JUnit 5 + golden 帧 | 与 Python 推理结果逐位比对（真实 so，不用 Fake） |
| Compose UI | `androidx.compose.ui:ui-test-junit4` | 页面状态、交互、导航 |
| 集成测试 | Android Instrumentation + 样本视频 | Media3 导出、端到端流水线 |
| Mock | MockK | 接口替身 |

### 9.2 红 → 绿 → 重构 循环

1. **红**：先写测试，描述期望行为；运行并确认测试**因正确原因失败**（编译通过、断言失败）。
2. **绿**：写最小实现让测试通过，不加入测试未要求的功能。
3. **重构**：在测试全绿的前提下改善结构；测试本身保持不变。
4. 每个提交都必须测试全绿。新增功能必须附带对应的测试提交记录。

### 9.3 测试命名与组织

- 命名格式：`givenX_whenY_thenZ` 或 `shouldXWhenY`；用中文注释说明业务场景。
- 每个模块对应一个测试类：`SegmentDetectorTest`、`PredictionCacheTest`、`ClipEngineTest`、`NcnnClassifierParityTest`。
- 领域逻辑纯函数测试放在 `src/test`；需要 Android 运行环境或真实文件的测试放在 `src/androidTest`。

### 9.4 覆盖率门槛（CI 卡点）

| 层 | 行覆盖率要求 |
|---|---|
| `domain/`（纯逻辑） | ≥ 90% |
| `data/`（可单测部分） | ≥ 75% |
| UI 关键路径（选视频 / 开始 / 取消 / 结果展示） | 100% |
| 整体 | ≥ 70% |

### 9.5 可测性设计约束（架构必须服从 TDD）

- 所有外部依赖（文件系统、SAF、Media3、ncnn）都通过 §6 的接口注入，**领域逻辑禁止直接调用 Android API**。
- `ClipEngine` 只依赖 `FrameExtractor` / `SegmentDetector` / `VideoExporter` / `NcnnClassifier`，单测用 Fake 实现驱动完整状态机与进度流。
- JNI 层由 Kotlin `NcnnClassifier` 接口包装；parity 测试走真实 so，其余测试用 Fake。
- 时间与协程调度器显式注入（`Clock` / `CoroutineDispatcher`），测试不依赖真实时间。
- 缓存路径通过构造器传入，测试使用临时目录。

### 9.6 不可用 Fake 替代的测试（保留真实依赖）

1. **预处理 parity（M0 已实测通过）**：golden 由 `tools/generate_golden.py` 用 Python ncnn 生成，3 组图像；Android JNI 在模拟器上运行 `NcnnClassifierParityTest`。**关键约束：argmax 必须完全一致**。数值容差实测：无缩放时差 1e-7、缩放时最大 2e-3（PIL BILINEAR 与 ncnn `from_pixels_resize` 缩放滤波实现不同），故概率容差取 5e-3。注意模型只有 3 类，且 `out0` 已过 Softmax。
2. **导出集成**：至少一段真实视频验证 Media3 `Composition` 输出可播放、时长符合预期。
3. **端到端回归**：3 段样本视频（单打 / 双打 / 含回放）对比服务端片段列表，边界偏差 ≤ `reserveHeader/Tail`。
4. **真机矩阵**：至少 3 档机型（低端 / 中端 / 旗舰），覆盖 Android 10 / 13 / 14+，验证 16 分钟 1080p 视频不 OOM。
5. **异常场景**：中途杀进程、切后台、来电中断、存储不足、取消操作。

---

## 10. 分阶段实施计划（每个里程碑按 TDD 循环推进）

| 里程碑 | 先写测试（红） | 再写实现（绿） | 产出 |
|---|---|---|---|
| **M0** | `NcnnClassifierParityTest`：golden JPEG 的 `argmax` 与 logits；`PreprocessTest`：CHW 布局、短边 640、CenterCrop 坐标 | CMake + JNI 桥接、模型复制到 `filesDir`、单帧分类 | 可对单张图分类且结果一致 |
| **M1 已完成** | `VideoChunkPlannerTest`（8）、`PredictionCacheTest`（6）、`ResumePlannerTest`（5）、`FrameExtractionContractTest`（2）、`ClipEngineStateFlowTest`（3，Turbine）、`MediaCodecFrameExtractorTest`（1，instrumentation） | `VideoChunkPlanner`/`FrameTimeline`、`PredictionCache`+`CacheStorage`、`ResumePlanner`、`MediaCodecFrameExtractor`、`ClipEngine`、`ClipForegroundService` | 40 JVM + 3 instrumentation 全绿 |
| **M2 已完成** | `SegmentDetectorTest`（5）、`ClipSegmentBuilderTest`（8：预留头尾、开头夹取、相邻 0.5s 间隔、覆盖跳过、最小长度、精彩球）、`ReplayHandlingTest`（4：锁定三类契约与回放非类别） | `BadmintonSegmentDetector`、`ClipSegmentBuilder`、`ClipConfig` 参数扩展 | 51 JVM + 3 instrumentation 全绿；时间轴 UI 待接 |
| **M3 已完成** | `ExportPlanTest`（4）、`ExportEngineTest`（3）、`Media3VideoExporterTest`（1）、`MediaStoreSaverTest`（1）、`ClipViewModelTest`（3）、`MainScreenTest`（4，Compose） | `ExportPlanner`/`ExportEngine`/`Media3VideoExporter`/`MediaStoreSaver`、`ClipViewModel`、`MainScreen`、`MainActivity` | **端到端 MVP 完成**：61 JVM + 9 instrumentation 全绿。Compose BOM 2024.12.01（2026.x 需 AGP 9.1） |
| **M4 基本完成** | `ModelSelectionTest`、`MatchTypeSwitchTest`、`MediaMetadataVideoDurationReaderTest`、`ClipJobRunnerTest`、`ClipJobCoordinatorTest`、`ClipForegroundServiceTest`、`TimelineMathTest`、`TimelineViewTest` | 上述全部 + `TimelineMath`/`TimelineView` 时间轴可视化、`UiState.Result.totalDurationSeconds` | 单双打切换、真实时长、前台服务驱动、时间轴可视化完成；JVM + 16 instrumentation 全绿。待办：真机矩阵、手动微调片段 |

**执行规则**：每个里程碑内部按 `红 → 绿 → 重构` 拆成多个小循环；不允许跨里程碑提前写实现。重构步骤必须保持全部既有测试通过。

---

## 11. 验收标准

**TDD 门禁（先于功能验收）**

- [ ] 每个功能提交都有对应的失败测试在先的记录，红→绿→重构循环可追溯。
- [ ] CI 上全部测试通过，覆盖率达到 §9.4 门槛（domain ≥ 90%，整体 ≥ 70%）。
- [ ] 未使用 Fake 替代 §9.6 中列出的 5 类真实依赖测试。

**功能验收**

- [ ] 16 分钟 / 1080p 视频端到端跑完，峰值内存 < 1GB，无 OOM。
- [ ] Golden 帧 parity：100% `argmax` 一致。
- [ ] 样本视频片段边界与 Python 服务端偏差 ≤ 预留头尾时长。
- [ ] 飞行模式下全流程可用，无任何网络请求。
- [ ] 导出视频可在系统播放器正常播放、可分享。
- [ ] 中途杀进程后重启可从上一个检查点继续。

---

## 12. 发布与分发（Release & Publish）

### 12.1 一键发布脚本

`scripts/release_publish.py` 串起「构建 → 签名校验 → 上传 APK → 上传源码包 → GitHub Release → 博客更新 → 公开核验」，设计目标是**幂等**：重复运行只替换受控区块，不叠加内容、不覆盖人工撰写的正文。

| 阶段 | 做法 | 失败即中断的校验 |
|---|---|---|
| 构建 | `gradle -p app assembleRelease -I <signing-init> --no-daemon`，签名配置由临时 init script 从 `app/local.properties` 读取（不改动受版本控制的 `build.gradle.kts`） | 产物存在 |
| 签名 | `apksigner verify --print-certs`，要求 v2 与 v3 均为 true（AGP 8 在 minSdk 24 下不输出 v1，Android 7.0+ 一律走 v2 校验） | `Verifies` + v2 + v3 必须出现 |
| 上传 | `ssh mkdir -p` → `scp` → 远端 `sha256sum` | 本地/远端 SHA-256 必须一致 |
| 源码 | 工作区必须干净；`git archive --format=tar.gz HEAD` 生成 `badminton-highlights-<version>-src.tar.gz` → 与 APK 同目录 `scp` → 远端 `sha256sum` | 工作区无未提交变更；本地/远端 SHA-256 一致 |
| GitHub Release | 按 `version` 归一化出 tag（`0.1.1` → `v0.1.1`）；`GET /releases/tags/<tag>` 命中则复用，否则创建；同名资产先删后传，APK 与源码包上传到 `uploads.github.com` | release 查询/创建成功；资产上传返回 200/201 |
| 文章 | Django admin 登录（CookieJar + CSRF + Referer/Origin）→ 读取原表单 → 替换下载区块（含源码仓库、源码包、AGPL 声明）→ POST 保存 | 登录成功、CSRF 存在、字段齐全 |
| 核验 | 公开页含下载链接、SHA-256、源码链接与 AGPL 声明；下载 URL 发 Range 请求返回 APK 魔数 `PK`；源码包 Range 返回 gzip 魔数 `\x1f\x8b`；GitHub 仓库返回 200 | 公开页 200、Range 200/206、源码仓库可访问 |

配置在 `scripts/release_config.yaml`（复制自 `release_config.example.yaml`），密码通过 `${FREERAIN_ADMIN_PASSWORD}` 从环境变量注入，**不得写入入库文件**；`source_url` 为必填项，缺失时脚本直接报错。GitHub Release 通道由 `github_repo` + `github_token`（`${GITHUB_TOKEN}`）启用，token 缺失时只告警并跳过，SSH 分发仍照常执行。keystore（`*.jks`）与 `app/local.properties` 均已在 `.gitignore` 中排除。

**用法**

```bash
FREERAIN_ADMIN_PASSWORD=xxx python3 scripts/release_publish.py              # 全流程
python3 scripts/release_publish.py --dry-run                     # 预演，不产生副作用
python3 scripts/release_publish.py --skip-build                  # 复用现有 APK
python3 scripts/release_publish.py --skip-build --skip-upload    # 仅更新文章
python3 scripts/release_publish.py --offline                     # Gradle 离线模式
python3 scripts/release_publish.py --skip-github                 # 不上传 GitHub Release
python3 scripts/release_publish.py --skip-build --publish        # 同时把草稿文章发布
```

**幂等机制**：正文下载区块用 `<!-- AUTOCLIP_DOWNLOAD_START/END -->` 包裹；若博客渲染器剥离 HTML 注释（实测 freerain.cloud 会剥离），回退到按 `## 下载安装` 标题切割替换。摘要的「文末可下载 APK 安装包。」最多追加一次。已验证连续两次运行后标题/SHA/链接各仅 1 处。文章默认保留原状态（草稿仍是草稿），只有显式传 `--publish` 才置为已发布；后台表单回填时多选字段（如「标签」）按多值提交，保存被拒会立刻抛出校验信息，不会静默通过。

**测试**：`python3 -m unittest discover -s scripts -p "test_*.py"`，覆盖区块注入/替换/幂等、表单字段提取、多选字段提交、Django 表单错误解析、payload 覆盖、配置解析、SHA-256、摘要幂等、tag 归一化、Release 资产 URL 与上传 URL 模板、`${ENV}` 占位符判定，共 23 例。发布脚本同样遵循 TDD：测试先行。

### 12.2 当前发布物

- 版本：`v0.1.2`，`versionCode=3`，`minSdk=24`（Android 7.0+），ABI `arm64-v8a` / `x86_64`。
- APK：`badminton-highlights-release.apk`，约 35 MB，自签名（RSA 2048，v2 + v3，证书有效期至 2054 年）。
- 签名密钥：`.tools/badminton-release.jks`（不在版本控制内），必须离线备份；丢失后已安装用户无法升级，只能卸载重装。
- 托管：`https://www.freerain.cloud/media/downloads/badminton-highlights-release.apk`（nginx `location /media/`，`application/octet-stream`，支持 Range）。
- 源码：GitHub `https://github.com/freerain2017/badminton-highlights`（tag `v0.1.0` / `v0.1.1` / `v0.1.2`）；同一下载目录提供 `badminton-highlights-v0.1.2-src.tar.gz`；GitHub Release 同名 tag 附 APK 与源码包。
- 对外文章：
  - 功能卖点版：https://www.freerain.cloud/article/badminton-offline-auto-clip/ （含下载区块）
  - 场景叙事版：https://www.freerain.cloud/article/badminton-clip-story-from-court/

### 12.3 分发合规（AGPL-3.0）

模型与算法来源 `hhoao/huji` 为 **AGPL-3.0**（Ultralytics）。项目现已按 AGPL-3.0 开源分发：

- 根目录 `LICENSE`（AGPL-3.0 全文）、`NOTICE`（版权、修改声明、第三方组件、无担保声明）与 `README.md`。
- App 内「关于 → 开源许可」展示版权、修改声明、无担保声明、许可证全文与源码地址；APK 内置 `assets/licenses/` 下的 AGPL、Apache-2.0、ncnn 与第三方声明。
- 每个发行版本都有对应源码：GitHub tag + 与 APK 同一下载区块的源码包 + GitHub Release 同名 tag 的资产，满足 AGPL §6(d) 的「同地提供」。
- 已分发的 `v0.1.0` 通过 tag `v0.1.0` 提供对应源码；`v0.1.1` 为带许可声明与源码链接的合规重发版本；`v0.1.2` 起启用 v3 签名并在 Android 13+ 申请通知权限。
- App 未申请 `INTERNET` 权限，无网络服务端，AGPL §13 不适用。
- 发布脚本在上传源码包失败时会直接中断，不允许「只发 APK 不发源码」。

---

## 13. 待确认事项

1. ~~**目标最低 Android 版本**~~ **已确定**：minSdk=24（Android 7.0），见 §12.2。
2. ~~**模型文件是否已就绪**~~ **已解决**：三件套已下载至 `assets/ncnn_models/badminton/{singles,doubles}/`，sha 校验通过（见 §4.3.1）。**已按 AGPL-3.0 开源并补齐 LICENSE/NOTICE/App 许可页/源码 tag/同页源码包**，见 §12.3。
3. **导出画质策略**：优先 remux（快、无损、切点对齐到关键帧）还是精确裁剪（慢、切点精确）。
4. **是否需要精彩球（great ball）二次筛选**：现有代码支持按 `minimum_duration_great_ball` 拆分输出。
