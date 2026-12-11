# BadmintonClips

完全离线的原生 Android 羽毛球视频自动剪辑工具：端侧抽帧、ncnn 推理、回合检测与
Media3 导出，视频不离开手机。支持单打/双打模型、长视频分块处理、中断续跑与
失败原因展示。

> **License: AGPL-3.0** · 源码：<https://github.com/freerain2017/badminton-highlights>

## 功能

- 完全离线：模型与推理全部在设备端，App 未申请 `INTERNET` 权限。
- 单打 / 双打切换，对应两套 ncnn 分类模型。
- 大视频按 120s 分块处理，可中断、可恢复。
- 自动识别打球片段，跳过捡球与间歇，合并导出成片。
- 处理进度、失败原因、历史记录与结果回看。

## 获取源代码

每个发布版本都提供对应源码：

- GitHub 仓库：<https://github.com/freerain2017/badminton-highlights>
- GitHub Release：与 tag 同名，附签名 APK 与对应源码包
- 发布 tag：`v0.1.0`（首次公开分发版本）、`v0.1.1`（AGPL 合规版本）
- 源码包：与 APK 同一下载区块提供 `badminton-highlights-<version>-src.tar.gz`

## 构建

环境：

| 组件 | 版本 |
|---|---|
| JDK | 17 |
| Android SDK | 36（compileSdk 36，minSdk 24） |
| Android NDK | 26.1.10909125 |
| CMake | 3.22.1 |
| Gradle | 8.10.2 |

项目未附带 Gradle Wrapper，使用本机 Gradle 或指定安装路径：

```bash
gradle -p app test
gradle -p app assembleDebug
gradle -p app assembleRelease
```

原生库 `libncnn.so` 已随 `app/src/main/jniLibs/` 提供；模型文件位于
`app/src/main/assets/ncnn/badminton/`，由 `MainActivity.copyModelAssets()` 在首次启动
时复制到应用私有目录。

## 模型来源

内置模型为 Ultralytics YOLO11n-cls 分类权重（3 类：pickball / playball /
transition），由 [hhoao/huji](https://github.com/hhoao/huji) 项目训练与分发。
本项目的 Kotlin/C++ 实现由该项目的 Python 算法流水线移植并修改而来，参考实现保留在
`huji-analysis/`。

模型权重以 AGPL-3.0 分发；完整第三方声明见 [NOTICE](NOTICE) 与
`app/src/main/assets/licenses/`。

## 许可证与声明

本项目以 **GNU Affero General Public License v3.0** 授权，见 [LICENSE](LICENSE)。
这是 copyleft 许可证：分发修改后的版本时，必须以 AGPL-3.0 提供完整对应源码。

- 修改声明与第三方组件：见 [NOTICE](NOTICE)。
- App 内「关于 → 开源许可」展示版权、修改声明、无担保声明与许可证全文。
- 本程序按「原样」提供，不提供任何明示或默示担保。
- App 为纯本地应用，无网络服务端，因此 AGPL §13 的网络交互条款不适用；下载页分发
  APK 时按 AGPL §6 提供对应源码（GitHub 仓库 + 同一下载区块的源码包）。

## 测试素材

`app/src/androidTest/assets/test/` 只包含合成视频 `sample_3s.mp4`、生成图片与
`golden.json`。开发期使用的比赛录像不随 APK 或源码分发。

## 贡献

提交代码即表示同意以 AGPL-3.0 授权你的贡献。请勿提交无权分发的比赛录像、模型或
其他第三方素材。
