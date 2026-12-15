# 第三方设计来源

电视端核心解码链路对齐以下成熟项目，详见控制端仓库 [THIRD_PARTY.md](https://github.com/zjh1934/lancast-phone/blob/main/THIRD_PARTY.md)。

| 项目 | 许可证 | 借鉴点 |
|---|---|---|
| [Genymobile/scrcpy](https://github.com/Genymobile/scrcpy) (158k★) | Apache-2.0 | 视频/控制通道分离、编码器配置帧处理、shell 服务端架构 |
| [magicsih/AndroidScreenCaster](https://github.com/magicsih/AndroidScreenCaster) | MIT | H.264 Annex B 原始流、长度前缀 TCP 分帧、MediaCodec 解码到 Surface |
| MyCast 类局域网投屏方案 | - | UDP 广播发现 + 控制/码流双通道分层 |
| AOSP MediaProjection 文档 | CC-BY | 硬解码与 Surface 渲染约束 |

电视端保持零第三方运行时依赖（老电视性能考虑），仅复用上述项目的协议与分层设计。
