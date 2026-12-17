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

**本机 IP 探测与遥控器按键（1.3 起）**

| 来源 | 借鉴点 |
|---|---|
| 腾讯云「Android端获取设备IP地址代码」 | 用 `NetworkInterface.getNetworkInterfaces()` 枚举全部网卡，只排除 loopback / anyLocal / IPv6，不用 `isSiteLocalAddress()` 限死私有网段 |
| Stack Overflow「通过以太网电缆连接时获取 Android 设备 IPv4 地址」「How to get the real IP address on Android application?」 | 电视盒子走以太网时 `WifiManager.getDhcpInfo()` 为 0；必须枚举网卡而非只问 WiFi |
| Android Developers「Android TV 上的方向键导航」（Media3） | 遥控器方向键作为 KeyEvent 到达 `dispatchKeyEvent`，需显式请求焦点 |
| 腾讯云「Android KeyEvent 点击事件分发处理流程」、51CTO「Android TV 中按键事件和焦点处理总结」 | 事件先经 `Activity.dispatchKeyEvent` → View 树 → 焦点 View 的 `onKeyListener`/`onKeyDown` → 最后才到 `Activity.onKeyDown`，故统一在前置入口拦截 |
| 程式碼之家「Android 屏蔽 Menu 鍵失效？改用 dispatchKeyEvent 統一攔截」 | Android 4.4+ `PhoneWindow` 可能先消费 `KEYCODE_MENU`，`onKeyDown` 拦不住 |
| CSDN「Android TV应用如何适配谷歌认证的遥控器按键事件？」 | Activity 启动后无任何 View 获得焦点，会导致首次方向键无响应 |

对应实现：`Config.localIps()` / `Config.networkInfo()`、`MainActivity.dispatchKeyEvent()`。

**运行日志与回传（1.7 起）**

| 来源 | 借鉴点 |
|---|---|
| scrcpy `Ln.java` | Level 分级、同时写 Android logger 与自建输出 |
| scrcpy `ControlChannel` / `DeviceMessageWriter` | 控制 socket 双向，设备→客户端消息复用同一连接 |
| Android Developers「日志信息泄露」 | 详细日志用内部存储自己管理、脱敏，不灌公共 logcat 缓冲区 |
| Android Developers「Logcat 命令行工具」 | 环形缓冲区思路 → 自建内存环形 + 磁盘轮转 |

实现：`RuntimeLog.java`、`ControlServer.sendLogs()`、`CastService` 的 `get_logs` 分支与 `pushLogsToPhone()`、`MainActivity` 连按两次【信息】键与诊断面板入口。

**控制协议与会话守护（1.5 起）**

| 来源 | 借鉴点 |
|---|---|
| scrcpy `DesktopConnection.java`（官方开发者文档） | 视频/音频/控制三类独立 socket，控制 socket 全双工 |
| scrcpy `ControlMessageReader.java` / `app/src/control_msg.c` / `Controller.java` | 一字节 type + 大端定长字段 + 长度前缀；解码后按 type 派发；未知类型即协议错 |
| scrcpy「面向开发者的文档」 | 内部协议随时可变、客户端必须版本匹配 → 本项目自定精简消息并做 `hello` 版本协商，不照抄线协议 |
| Android Developers「擷取影片和音訊播放」 | MediaProjection 令牌撤销回调 → 会话守护与明确失败 |

对应实现：`ControlMessage.java`、`ControlServer.readOne()`、`CastService.watchdog` / `reset_video`、`VideoServer` 读超时、`Decoder` 有限重试。

电视端保持零第三方运行时依赖（老电视性能考虑），仅复用上述项目的协议、分层与布局设计。
