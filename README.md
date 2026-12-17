# 幻屏 · 电视端（LanCast TV）

电视上只装这一个 APK，手机装[幻屏 · 控制端](https://github.com/zjh1934/lancast-phone)。
同一 WiFi 下，手机想让电视播哪个 App 就播哪个 App，而且手机前台可以照常刷，互不打扰。

## 直接下载（直链永久不变）

> https://github.com/zjh1934/lancast-tv/releases/download/latest/lancast-tv.apk

每次 push 或手动触发 CI，都会覆盖 `latest` 这个 Release 里的同名文件，**链接永远不用换**。

## 固定的包名与签名

| 项 | 值 |
|---|---|
| applicationId | `com.lancast.tv` |
| 签名 | 仓库内 `signing/lancast.jks`（debug / release 共用同一把） |
| versionCode | 7 |
| versionName | 1.6 |
| minSdk / targetSdk | 21（Android 5.0）/ 35 |

包名和签名都写死在 `app/build.gradle`，CI 不生成随机 debug keystore，所以以后每次更新都是**直接覆盖安装**，不会「应用未安装 / 签名冲突 / 反复重装」。

## 电视端做了什么

- 零第三方依赖，纯 `MediaCodec` 硬解码 + `SurfaceView`，APK 极小，性能很差的电视盒子也跑得动
- 开机自启、前台服务常驻，随时等着手机来连
- 双发现机制：UDP 广播（`47831`）+ NSD/mDNS（`_lancast._tcp.`），路由器关了广播也能找到
- 固定 6 位配对码，防止局域网里别的设备乱连
- 电视遥控器按【菜单 / Info】键弹出「最近投屏」列表，可**反向让手机切换应用**；方向键、确认、媒体键、音量键直接操作手机后台屏上的应用；连按两次【返回】停止投屏
- 投屏画面起来后信息卡自动隐藏，不再挡住内容；待机时 IP / 配对码常驻方便手机手动填
- 视频 H.264、声音 AAC，均由电视硬解码

## 端口

| 端口 | 协议 | 用途 |
|---|---|---|
| 47831 | UDP 广播 | 电视宣告自己（名称 / IP / 配对码） |
| 47832 | TCP，一行一个 JSON | 控制通道 |
| 47833 | TCP，`[4字节长度][1字节类型][负载]` | H.264 / AAC 码流 |

## 老电视 / 盒子的兼容性（1.1 起）

针对"装不上"做的三件事，参考 Android Developers「处理 TV 硬件」「应用签名」「uses-feature」及 GitHub 上 my-tv / NMTV / Home Assistant Android 等 TV 项目的实际配置：

- **minSdk 23 → 21**：Android TV 平台本身从 API 21 起，很多老盒子停在 Android 5.x，原值会直接报 `INSTALL_FAILED_OLDER_SDK`。代码已审计：`AudioAttributes` / `MediaCodec` / `NsdManager` / `Notification.Builder` 均 API 21 可用；26 / 29 / 34 的 API 全部有 `Build.VERSION.SDK_INT` 分支保护
- **显式 v1+v2+v3 三签**：Android 7 以下只认 v1(JAR) 签名，Android 11+ 又必须有 v2+；AGP 8.x 的默认方案随 `minSdk`/版本变化，CI 改用官方 `apksigner` 显式三签（`--min-sdk-version 21`），并硬性校验 v1/v2 都通过才发版
- **补全 `uses-feature required=false`**：除 `touchscreen` 外补上 `faketouch` / `telephony` / `camera` / `nfc` / `location.gps` / `microphone` / `sensor` / `screen.portrait` / `wifi`。部分权限会隐含硬件要求，不显式声明非必需，安装器会判定"与设备不兼容"

## 待机面板不再裁字（1.2 起）

1.1 真机截图暴露：标题被右半屏卡片切断、IP 下面孤零零一个数字、配对码只剩一位、"配对码"标签被挤到卡片底部变形——**6 位配对码看不全就等于没法在手机端手动配对**。根因是固定 `dp`/`sp` 遇上盒子的 density 与分辨率不自洽：dp/sp 按错误的 density 放大，LinearLayout 高度不够就把后面的子视图压缩、裁切。

1.2 按官方 TV 布局规范重做（`TvUi.java`，纯 framework 零依赖）：

- 以 **MDPI 960×540 为逻辑基准**（1px=1dp），把屏幕像素等比映射出 `scale`，**完全不读 `density`**，绕开密度假象
- 内容落在 **5% 过扫安全区**（左右 48dp、上下 27dp），背景仍铺满全屏
- 字号按"逻辑 px × scale"设置，再用 `TextPaint.measureText` **二分搜索**保证每个 TextView 单行放得下；最后按列可用高度整体等比收缩一次
- 所有文本 `maxLines="1"` + `includeFontPadding="false"`，从根上杜绝折行出单个字符、标签错位
- 布局完成后、窗口获得焦点、网络文本变化、卡片重新显示时都会重算

CI 每次构建生成 `compat-report.txt`（`aapt2 dump badging` 的 minSdk/特性/签名 + SHA-256），写进 Release 说明并作为 Actions artifact，**不做成 Release 资产**，避免订阅 App 自动下载时误取非 APK 文件。

## IP 显示不出来 / 遥控器没反应（1.3 起）

1.2 真机反馈：`电视 IP` 显示 `0.0.0.0`（截图里配对码 547225 正常，只有 IP 拿不到），且遥控器怎么按都没反应。

**IP**：旧实现用 `InetAddress.isSiteLocalAddress()` 筛地址，只认 10/8、172.16/12、192.168/16；盒子若用运营商/广电定制网段、CGNAT 或以太网非私有地址就一个都匹配不上，随后回退到 `WifiManager.getDhcpInfo().ipAddress`，以太网盒子该项为 0 时**直接 return "0.0.0.0"**。1.3 改为枚举全部网卡、只排除回环/通配/169.254 链路本地，按网卡名（wlan/eth/en）与是否私有地址排序去重，WiFi 兜底只在值非 0 时加入；`0.0.0.0` 只在真的一个 IPv4 都没有时才出现。UDP 广播宣告的也是同一个首选 IP，所以这个修复同时让手机端自动发现拿到有效地址。

**遥控器**：旧实现只在 `Activity.onKeyDown()` 里处理，而事件链是 `dispatchKeyEvent` → View 树 → 焦点 View → `Activity.onKeyDown`（最后一环），`KEYCODE_MENU` 还可能被 `PhoneWindow` 先消费；加上 `SurfaceView` 与 `info_card` 都没声明焦点，Activity 启动后可能没有任何 View 持有焦点。更要命的是待机态"没连手机"时，方向键/媒体键本来就只能转发给手机、`requestKey` 返回 false，于是**所有按键都静默无反应**。

1.3 改动：
- 按键统一在 `dispatchKeyEvent()` 拦截（官方 Media3 TV 文档与 TV 按键分发实践的做法）；`SurfaceView` 声明不抢焦点，`info_card` 声明可获焦点并在 `onCreate` / 窗口聚焦时 `requestFocus()`
- 待机态**每次按键都有屏幕反馈**（左半屏黄色提示行，5 秒后恢复默认）：`"遥控器正常 · 方向键 ↑ 已收到，等待手机连接"`、`"返回键已收到 · 2.5 秒内再按一次停止投屏"`、连上手机后显示 `"已转发到手机：..."`
- **【菜单】键一定有用**：有投屏记录时弹出「最近投屏」列表；没有记录时弹出「网络诊断」面板。【Info】键强制开诊断，没连手机时【确认】键也开诊断
- 诊断面板纯本地可读：首选 IP、其它候选 IP、活动网络、网卡列表、配对码、三个端口、系统版本、手机连接状态、前台服务状态。方向键浏览，返回/菜单收起
- 面板打开时方向键与确认键交给 `ListView` 自己滚动选中，不在 Activity 层吞掉

| 遥控器按键 | 待机（没连手机） | 连上手机 |
|---|---|---|
| 菜单 / Info | 网络诊断 / 最近投屏列表 | 同左 |
| 确认 | 打开网络诊断 | 转发给手机后台屏 |
| 方向键 / 媒体键 / 音量 | 屏上显示"已收到，等待手机连接" | 转发给手机后台屏 |
| 返回 | 首次提示、2.5 秒内再按提示"无需停止" | 首次转发、双击请求停止投屏 |

## 1.4：投屏链路不再被解码时序掐断

配合控制端 1.4 的链路修正：旧版 `start` 命令在 `SurfaceView` 的 Surface 尚未有效时，直接回 `error 电视解码器未就绪`，手机端收到就整体放弃，用户表现为"点开始投屏没反应"。1.4 改为：

- `start` 先返回 `ready` 并把 `w/h/audio` 记下，让手机把码流发过来；
- 解码器由 `tryStartDecoder()` 在「Surface 有效 + 视频连接已建立」时启动，`VideoServer.onConnected()` 与 `CastService.setSurface()` 谁先谁后都不影响；
- 状态区分「正在投屏 / 等待画面」，面板上能看到当前阶段。

控制端默认走 Android 14+ 官方「共享某个应用」（免 Shizuku，手机前台照常用别的软件），可选 Shizuku 可信虚拟屏方式。详见[控制端 README](https://github.com/zjh1934/lancast-phone)。

## 2.0：待机文案对齐后台投屏基线
标题改「后台投屏」，提示行「电视端已就绪，请在手机 App 里选择本电视」，标签「本机地址」；退出确认框标题改「退出后台投屏？」。大屏缩放、5% 过扫安全区、返回确认框、解码异常自动恢复、日志回传都不变。

## 1.9：按官方 TV 规范改返回，解码异常自动恢复

- **返回键**：查 Android TV「电视导览 / 返回按钮操作」与「TV 应用核对清单」后，确认 1.8 的"连按两次返回退出"违反"BACK 行为一致可预测"，且官方示例就是 NO/YES 退出确认框。改成单次 BACK 弹「退出幻屏？」，D-pad 选「是，退出」→ 先 `requestStop()` 再 `finish()`；诊断面板的退出项保留。
- **双向自动恢复**：对齐 scrcpy `Controller.TYPE_RESET_VIDEO`。解码器启动失败或异常时，通过构造回调主动发 `reset_video` 请手机端只重建视频 socket；收到手机端 `reset_decoder` 则 `decoder.stop() + tryStartDecoder()`。全程不需要用户操作。
- **协议错分类**：未知命令、超长控制消息、未知二进制类型都记 `PROTO` 错误（对齐 `ControlProtocolException`），不再静默吞掉继续跑。
- 沙盒里用真实 API 37 framework 真编译全部 13 个源文件通过。

## 1.8：连上就回传日志、按返回真的能退出

第一份真机日志显示电视端日志一次都没回到手机（导出第二节为空），而且"按返回也退出不了"：BACK 被 `dispatchKeyEvent` 全吞，App 永远退不出去。

- **自动回传**：控制通道 `hello` 配对成功后，电视端延迟 700ms 主动把本机日志分块推给手机（`onHelloOk` → `autoPushLogs`，每条控制连接只推一次）；手机端不必找按钮，也能被动开会话接收。`get_logs` 拉取、连按两次【信息】、诊断面板一键回传仍保留。
- **返回键**：第一次 BACK 仍转发给手机后台屏并提示"2.5 秒内再按一次退出应用"；第二次先 `requestStop()` 再 `finish()`，退出动作真的发生。诊断面板新增「退出应用」项。
- **异常进日志**：视频/音频解码器启动失败写完整错误栈；自动回传的块数与发送结果留痕。电视端"画面刚上屏就断了"的线索终于能回到开发者手里。
- 配对码脱敏改成只按 `code=` / `"code":` 上下文掩码，不再误伤导出文件名与时间戳。

## 1.7：详细运行日志 + 一键回传手机

这版专门方便找 bug，电视端自己就把运行过程记全：

- `RuntimeLog` 落盘到 `<filesDir>/logs/runtime.log`（256 KB 轮转），内存留最近 4000 行；分级、HEADER（机型/系统/协议/版本）、崩溃钩子、配对码掩码
- 记录：服务装配与端口、IP 候选、控制连接/命令/异常、视频连接与每 200 帧统计、读超时、解码器启动与缓冲重试、watchdog 降级、Surface 变化、遥控器按键、诊断面板、状态迁移
- **一键回传**：连按两次遥控器【信息】键，或在【菜单】诊断面板里选「一键回传日志到手机」→ 通过控制 socket 分块发 `log_chunk`/`log_end` 给手机，屏幕上有明确反馈；没连手机时提示本机已落盘
- 手机端【设置 → 日志与诊断 → 拉取电视日志】也会触发同样的回传；老版本电视不支持时，手机端明确提示升级
- 诊断面板新增「日志：N 行 / 本机已落盘」，一眼确认日志组件在跑

日志不依赖手机、不依赖网络、不用 logcat 权限；盒子重启后由开机自启服务继续记。

## 1.6：触摸控制消息与构建容错

- 控制消息补齐 `TYPE_INJECT_TOUCH` / `TYPE_INJECT_KEYCODE` 的解码（`toJson`），电视端 `handle` 对 `touch` 只回报状态、不再判"未知命令"；触摸注入实际由手机侧 shell 常驻 Binder 完成（见控制端 README）
- 编译阶段对 Maven Central 的 `429 Too Many Requests` 做 Gradle 内部退避（10 次）与 workflow 条件重试（仅命中限流才重试，真实编译错误不掩盖），避免"网络抖一下就要重推代码"

## 1.5：控制协议与会话守护

配合控制端 1.5，电视端不再是"收一行 JSON 就完事"：

- `ControlServer` 首字节判别：`0x7B('{')` 走 JSON 行，其余按 `[u8 type][u16 大端长度][payload]` 读二进制控制消息，解码成等价 JSON 交给原有 `handle()` 派发（scrcpy `ControlMessageReader` + `Controller` 的分层）
- `hello` 版本协商：手机声明 `v=2`，本端回 `status` 带 `v=2` / `bin=true`；老手机不带 `v` 时按 v1 继续用 JSON，**不会把已装的旧控制端踢掉**
- 新增 `reset_video`（重置解码器重新起画）与 `key`（二进制反向通道转 `request_key` 给手机）
- 会话守护：`T_HEARTBEAT` 更新 `idleMs`；`VideoServer` 读超时 15 秒触发 `onGone`；`CastService` 每 3 秒检查，超过 15 秒无帧把状态从「正在投屏」降为「等待画面」，不再黑屏挂着
- 解码输入缓冲拿不到时有限重试 12 次，不静默丢帧

控制端 `tests/gate.py` / `tests/chain_sim.py` 复刻了这套混合帧与版本协商，含 bad-PIN、TV-drop、Surface 延迟、权限被拒、降级参数五类边界用例。

## 还是装不上？按提示对号入座

| 电视提示 / adb 错误 | 原因与处理 |
|---|---|
| `INSTALL_FAILED_OLDER_SDK` / "此应用与设备不兼容" | 系统低于 Android 5.0；1.1 已降到 minSdk 21 |
| `INSTALL_PARSE_FAILED_NO_CERTIFICATES` / "解析包错误" | 签名方案或下载损坏；1.1 已三签，重下一次并核对 Release 说明里的 SHA-256 |
| `INSTALL_PARSE_FAILED_*` / 下载文件大小不对 | 下载被截断；核对 Release 说明里的文件大小与 SHA-256 |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` / "签名不一致" | 之前装过别的签名的同名包，先卸载旧版 |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | 已装版本更新，1.8 的 versionCode 已升到 9 |
| `INSTALL_FAILED_NO_MATCHING_ABIS` | 本 APK 纯 Java 无 so，理论上不该出现；出现则是设备系统异常 |
| `INSTALL_FAILED_INSUFFICIENT_STORAGE` | 盒子空间太小，安装需约 2–3 倍 APK 空间 |
| 装上后桌面找不到图标 | 需支持 `LEANBACK_LAUNCHER` 的启动器；本包已声明，用电视的应用抽屉/当贝市场打开 |

用 `adb connect 盒子IP` 后 `adb install -r lancast-tv.apk` 能看到上面这些精确错误码，比电视上的笼统提示好排查。

## CI

`.github/workflows/build.yml`：`assembleRelease` → `apksigner` 三签 → `apksigner verify` 硬性校验 → 生成兼容性报告 → `gh release upload latest ... --clobber` + 发 `build-<run>` Release 供订阅 App 推新。
在仓库 Actions 页点「Run workflow」即可手动重跑。

## 许可

MIT。核心实现对齐成熟开源项目（scrcpy 虚拟显示 / 分帧、Shizuku-API、AndroidScreenCaster 等），第三方声明见 [THIRD_PARTY.md](THIRD_PARTY.md)。
