package com.lancast.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Surface;

import org.json.JSONObject;

public class CastService extends Service {
    private static final String CH = "lancast_tv";
    public interface Listener { void onState(String state, String label); }

    private static volatile Listener sListener;
    private static volatile CastService sInstance;

    public static void setListener(Listener l) {
        sListener = l;
        if (sInstance != null) sInstance.pushUi();
    }
    public static CastService get() { return sInstance; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Discovery discovery;
    private ControlServer control;
    private VideoServer video;
    private Decoder decoder;
    private volatile Surface surface;
    private volatile String state = "待连接";
    private volatile String label = "";
    private int vw = 1280, vh = 720;
    private boolean audioWanted = false;
    private int peerVersion = 1;
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if ("正在投屏".equals(state) && decoder.idleMs() > 15000) {
                state = "等待画面";
                pushUi();
            }
            main.postDelayed(this, 3000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        sInstance = this;
        makeChannel();
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(1, n);

        decoder = new Decoder();
        discovery = new Discovery(this);
        discovery.start();
        control = new ControlServer(new ControlServer.Callback() {
            @Override public String onCommand(String line) { return handle(line); }
            @Override public void onPhoneGone() {
                state = "待连接"; label = "";
                decoder.stop();
                pushUi();
            }
        });
        control.start();
        video = new VideoServer(new VideoServer.Callback() {
            @Override public void onConnected() {
                // Surface 可能比视频连接晚就绪；真正启动解码交给 tryStartDecoder
                tryStartDecoder();
                state = decoder.isRunning() ? "正在投屏" : "等待画面";
                pushUi();
            }
            @Override public void onFrame(Protocol.Frame f) { decoder.feed(f); }
            @Override public void onGone() {
                decoder.stop();
                state = "已连接";
                pushUi();
            }
        });
        video.start();
        main.postDelayed(watchdog, 3000);
        pushUi();
    }

    private void makeChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel c = new NotificationChannel(CH, "幻屏投屏服务",
                        NotificationManager.IMPORTANCE_LOW);
                c.setDescription("保持局域网投屏监听");
                nm.createNotificationChannel(c);
            }
        }
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("幻屏 · 电视端")
                .setContentText("正在等待手机连接 · " + Config.localIp(this))
                .setOngoing(true).build();
    }

    private String handle(String line) {
        try {
            JSONObject j = new JSONObject(line);
            String cmd = j.optString("cmd", "");
            switch (cmd) {
                case "hello": {
                    String code = j.optString("code", "");
                    if (!Config.pairCode(this).equals(code))
                        return "{\"cmd\":\"error\",\"msg\":\"配对码不正确\",\"fatal\":true}";
                    // 版本协商：手机声明 v=2 且本端支持时才启用二进制控制消息
                    peerVersion = Math.min(j.optInt("v", 1), Protocol.VERSION);
                    state = "已连接";
                    pushUi();
                    return status();
                }
                case "reset_video": {
                    // scrcpy Controller.TYPE_RESET_VIDEO：重置 surfaceCapture 后重新起画
                    decoder.stop();
                    tryStartDecoder();
                    state = decoder.isRunning() ? "正在投屏" : "等待画面";
                    pushUi();
                    return status();
                }
                case "key": {
                    // 二进制控制消息反向通道：转成 request_key 推给手机
                    return requestKey(j.optInt("key", 0)) ? status() : "{\"cmd\":\"error\",\"msg\":\"未连接手机\"}";
                }
                case "touch": {
                    // 触摸注入在手机侧 shell 完成；电视端只回报状态，不误判为未知命令
                    return status();
                }
                case "start": {
                    vw = j.optInt("w", 1280);
                    vh = j.optInt("h", 720);
                    audioWanted = j.optBoolean("audio", false);
                    label = j.optString("label", "");
                    Config.pushRecent(this, j.optString("pkg", ""), label);
                    // 1.4：不再因为 Surface 这一帧还没就绪就返回 error 掐断整条链路。
                    // 先回 ready 让手机把码流发过来，解码器由 onConnected / setSurface 启动。
                    tryStartDecoder();
                    state = decoder.isRunning() ? "正在投屏" : "等待画面";
                    pushUi();
                    return "{\"cmd\":\"ready\",\"port\":" + Protocol.VIDEO_PORT + "}";
                }
                case "switch": {
                    label = j.optString("label", "");
                    Config.pushRecent(this, j.optString("pkg", ""), label);
                    pushUi();
                    return status();
                }
                case "stop": {
                    decoder.stop();
                    label = "";
                    state = "已连接";
                    pushUi();
                    return status();
                }
                case "ping": return "{\"cmd\":\"pong\"}";
                default: return "{\"cmd\":\"error\",\"msg\":\"未知命令\"}";
            }
        } catch (Exception e) {
            return "{\"cmd\":\"error\",\"msg\":\"JSON 解析失败\"}";
        }
    }

    private String status() {
        try {
            return new JSONObject()
                    .put("cmd", "status")
                    .put("state", state)
                    .put("label", label)
                    .put("tv", Config.deviceName(this))
                    .put("code", Config.pairCode(this))
                    .put("port", Protocol.VIDEO_PORT)
                    .put("v", Protocol.VERSION)
                    .put("bin", peerVersion >= 2).toString();
        } catch (Exception e) { return "{\"cmd\":\"status\"}"; }
    }

    private void pushUi() {
        main.post(() -> {
            Listener l = sListener;
            if (l != null) l.onState(state, label);
        });
    }

    /** Surface 与视频连接谁先谁后都不影响：条件齐了就启动解码。 */
    private void tryStartDecoder() {
        if (!decoder.isRunning() && surface != null && surface.isValid()
                && vw > 0 && vh > 0)
            decoder.start(surface, vw, vh, audioWanted);
    }

    public void setSurface(Surface s) {
        surface = s;
        if (s == null) {
            decoder.stop();
            if ("正在投屏".equals(state)) state = "等待画面";
        } else if ("正在投屏".equals(state) || "等待画面".equals(state)) {
            tryStartDecoder();
            state = decoder.isRunning() ? "正在投屏" : "等待画面";
        }
        pushUi();
    }

    /** 电视遥控器也能让手机切换投屏的应用 */
    public boolean requestSwitch(String pkg, String label) {
        try {
            return control.send(new JSONObject().put("cmd", "request_switch")
                    .put("pkg", pkg).put("label", label).toString());
        } catch (Exception e) { return false; }
    }

    /** 电视遥控器 -> 手机后台屏的定向按键（input -d N） */
    public boolean requestKey(int key) {
        try {
            return control.send(new JSONObject().put("cmd", "request_key").put("key", key).toString());
        } catch (Exception e) { return false; }
    }

    /** 遥控器在待机态也要知道"手机连没连上"，否则按键静默无反馈。 */
    public boolean hasPhone() { return control != null && control.isConnected(); }

    public boolean requestStop() { return control.send("{\"cmd\":\"request_stop\"}"); }

    @Override public int onStartCommand(Intent i, int flags, int startId) { return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onDestroy() {
        main.removeCallbacks(watchdog);
        sInstance = null;
        if (discovery != null) discovery.stop();
        if (control != null) control.stop();
        if (video != null) video.stop();
        if (decoder != null) decoder.stop();
        super.onDestroy();
    }
}
