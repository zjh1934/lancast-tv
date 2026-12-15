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
| versionCode | 1 |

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

## CI

`.github/workflows/build.yml`：`assembleRelease` → 拷贝成 `lancast-tv.apk` → `gh release upload latest ... --clobber`。
在仓库 Actions 页点「Run workflow」即可手动重跑。

## 许可

MIT。代码里的协议与思路参考了 scrcpy 的虚拟显示设计、AOSP 媒体投影文档及若干 MediaProjection+MediaCodec 局域网投屏开源示例，均为全新实现。
