# 第三方设计来源

电视端核心解码链路对齐以下成熟项目，详见控制端仓库 [THIRD_PARTY.md](https://github.com/zjh1934/lancast-phone/blob/main/THIRD_PARTY.md)。

| 项目 | 许可证 | 借鉴点 |
|---|---|---|
| [Genymobile/scrcpy](https://github.com/Genymobile/scrcpy) (158k★) | Apache-2.0 | 视频/控制通道分离、编码器配置帧处理、shell 服务端架构 |
| [magicsih/AndroidScreenCaster](https://github.com/magicsih/AndroidScreenCaster) | MIT | H.264 Annex B 原始流、长度前缀 TCP 分帧、MediaCodec 解码到 Surface |
| MyCast 类局域网投屏方案 | - | UDP 广播发现 + 控制/码流双通道分层 |
| AOSP MediaProjection 文档 | CC-BY | 硬解码与 Surface 渲染约束 |

**待机面板布局（1.2 起）**

| 来源 | 借鉴点 |
|---|---|
| Android Developers「布局」「构建 TV 布局」 | MDPI 960×540 设计基准（1px=1dp）、5% 过扫安全区（左右 48dp / 上下 27dp）、横向布局、远距离可读的大字号 |
| Android Developers「自动调整 TextView 的大小」 | autosize 的"按可用尺寸均匀缩放"思路；因 minSdk 21 且零依赖，改用 `TextPaint.measureText` 二分实现 |
| Stack Overflow「Auto Scale TextView Text to Fit within Bounds」/ [xuhongfeng/auto-resize-textview](https://github.com/xuhongfeng/auto-resize-textview) | `TextPaint` + 二分搜索把文本压进可用宽高的写法 |
| GitHub「Android TV 上 1080p / 4K 的 UI 缩放调研报告」 | 平台 density 与分辨率不自洽时 dp/sp 整体失控；建议 1080p 逻辑基准 + 5% 安全边距，不读 density |
| [jellyfin/androidtv #423](https://github.com/midasvo/jellyfin-androidtv/issues/423) | 文字落进 overscan 边距被裁、固定高度挤压后续行的真实案例 |

对应实现：`app/src/main/java/com/lancast/tv/TvUi.java`（纯 framework，零依赖）。

电视端保持零第三方运行时依赖（老电视性能考虑），仅复用上述项目的协议、分层与布局设计。
