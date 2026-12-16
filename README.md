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
| versionCode | 3 |
| versionName | 1.2 |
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

## 还是装不上？按提示对号入座

| 电视提示 / adb 错误 | 原因与处理 |
|---|---|
| `INSTALL_FAILED_OLDER_SDK` / "此应用与设备不兼容" | 系统低于 Android 5.0；1.1 已降到 minSdk 21 |
| `INSTALL_PARSE_FAILED_NO_CERTIFICATES` / "解析包错误" | 签名方案或下载损坏；1.1 已三签，重下一次并核对 Release 说明里的 SHA-256 |
| `INSTALL_PARSE_FAILED_*` / 下载文件大小不对 | 下载被截断；核对 Release 说明里的文件大小与 SHA-256 |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` / "签名不一致" | 之前装过别的签名的同名包，先卸载旧版 |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | 已装版本更新，1.2 的 versionCode 已升到 3 |
| `INSTALL_FAILED_NO_MATCHING_ABIS` | 本 APK 纯 Java 无 so，理论上不该出现；出现则是设备系统异常 |
| `INSTALL_FAILED_INSUFFICIENT_STORAGE` | 盒子空间太小，安装需约 2–3 倍 APK 空间 |
| 装上后桌面找不到图标 | 需支持 `LEANBACK_LAUNCHER` 的启动器；本包已声明，用电视的应用抽屉/当贝市场打开 |

用 `adb connect 盒子IP` 后 `adb install -r lancast-tv.apk` 能看到上面这些精确错误码，比电视上的笼统提示好排查。

## CI

`.github/workflows/build.yml`：`assembleRelease` → `apksigner` 三签 → `apksigner verify` 硬性校验 → 生成兼容性报告 → `gh release upload latest ... --clobber` + 发 `build-<run>` Release 供订阅 App 推新。
在仓库 Actions 页点「Run workflow」即可手动重跑。

## 许可

MIT。核心实现对齐成熟开源项目（scrcpy 虚拟显示 / 分帧、Shizuku-API、AndroidScreenCaster 等），第三方声明见 [THIRD_PARTY.md](THIRD_PARTY.md)。
