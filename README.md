# 后台投屏 · 电视端 (lancast-tv)

和手机端 [lancast-phone](../lancast-phone) 配套使用：手机上选一个 App，**在手机后台的虚拟屏幕里运行**，
画面和声音实时推到这台电视上；手机前台照常使用，互不影响。

- 包名固定：`com.lancast.tv`（签名也固定，CI 每次构建都能直接覆盖安装）
- 体积很小（几百 KB）、纯系统 API、H.264 硬解码，适合性能一般的电视
- 待机界面显示本机 IP 和 6 位配对码；手机第一次连接时输入一次即可
- 自带前台服务常驻监听：手机一发起投屏，电视会自动跳到投屏画面，结束后自动退回

兼容范围：支持 **Android 4.4（API 19）及以上**的老电视/老盒子；H.264 解码自动适配新老系统（API19 用 getInputBuffers，API21+ 用 getInputBuffer）。


## 3.0：换成能跑通的引擎（2026-12-17）

此前 1.0–2.0 是手搓 `MediaCodec` + 反射 `DisplayManager`/`VirtualDisplay` + 反射 `InputManager` + 自造协议与状态机，链路一直没跑通。3.0 直接以同账号下 `zjh1934/bgcast-tv` 的一轮交付为基线移植：

- **引擎**用 scrcpy 官方服务端 v4.0（CI 下载发布包打进 `assets`），Shizuku 以 shell 权限启动 `app_process`，`new_display=WxH/DPI` + `start_app=+包名` 一行解决后台虚拟屏、H.264 编码、音频采集、防休眠、触摸/按键注入；中继把三条流转发给电视和手机预览。
- **保留**本项目原有固定包名 `com.lancast.tv`、原有签名 `signing/lancast.jks`、原有固定直链与 `build-N` 订阅源，覆盖安装不换包名不换密钥。
- 端口改到 46888/46889/46890、`scid` 前缀改 `5cc`，与已装的 bgcast 端错开，两个 App 可共存、不会互抢端口或互杀服务端进程。
- 本地门槛：两端 19 个 Java 源文件用 ecj + 真实 API 37 framework 真编译；fake TV + 真实 TCP 收发的端到端 harness 覆盖 hello/会话/配置/帧/音频/心跳、bad-PIN、TV-drop；推送前静态门槛 21/21。

## 下载安装

GitHub Actions 每次推送都会构建，并发布到固定地址（仓库需为 public）：

```
https://github.com/zjh1934/lancast-tv/releases/download/latest/lancast-tv.apk
```

安装到电视的几种办法（任选）：

1. U 盘：把 `lancast-tv.apk` 拷进 U 盘，插电视，用电视自带文件管理器安装；
2. 手机 Termux：`pkg install android-tools`，电视开启「网络调试/ADB 调试」后  
   `adb connect 电视IP:5555 && adb install -r lancast-tv.apk`；
3. 电视浏览器 / 当贝等应用市场直接下载上面的链接。

之后升级：重新执行同样的安装即可（覆盖安装，配对码和设置都保留）。

## 使用

1. 电视和手机连同一个 Wi-Fi/局域网，打开电视端「后台投屏」，看到 IP 和配对码；
2. 手机端选择这台电视（会自动发现），首次输入配对码；
3. 在手机端点一个 App，电视就开始显示。遥控器：方向键/确定/返回会转发到手机虚拟屏里的 App；  
   **长按返回键约 1 秒 = 结束投屏**；音量键、主页键仍由电视系统处理。

## 协议

两端用 TCP 46888（视频/音频/按键）+ UDP 46889（发现）通信，协议见 `Proto.java`。
