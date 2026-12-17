package com.lancast.tv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 电视端接收核心：监听 TCP(收视频/音频) 和 UDP(被手机发现)，与界面(Activity)解耦。
 * 即使 Activity 不在前台，音频也会继续播放；收到手机连接时会自动把界面拉到前台。
 */
final class ReceiverCore {
    private static final String TAG = "LanCastTV";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 界面侧接口，所有回调都在网络线程里。 */
    interface Sink {
        void onConnected(String phoneName);

        void onSession(int w, int h);

        void onConfig(byte[] cfg);

        void onFrame(boolean key, long pts, byte[] buf, int off, int len);

        void onTitle(String title);

        void onStop();
    }

    private static ReceiverCore inst;

    static synchronized ReceiverCore get(Context c) {
        if (inst == null) {
            inst = new ReceiverCore(c.getApplicationContext());
        }
        return inst;
    }

    private final Context app;
    private final String pin;
    private final String deviceName;
    private final PcmPlayer pcm = new PcmPlayer();
    private final ExecutorService sender = Executors.newSingleThreadExecutor();

    private volatile Sink sink;
    private volatile Conn cur;
    private volatile boolean running = true;
    private boolean started;
    private ServerSocket tcp;
    private DatagramSocket udp;
    private WifiManager.MulticastLock mcLock;

    private volatile int lastW;
    private volatile int lastH;
    private volatile byte[] lastConfig;
    private volatile String lastTitle;
    private long lastKeyReq;

    private ReceiverCore(Context app) {
        this.app = app;
        SharedPreferences sp = app.getSharedPreferences("lancast_tv", Context.MODE_PRIVATE);
        String p = sp.getString("pin", null);
        if (p == null || p.length() != 6) {
            p = String.valueOf(100000 + new Random().nextInt(900000));
            sp.edit().putString("pin", p).apply();
        }
        this.pin = p;
        this.deviceName = Build.MODEL != null ? Build.MODEL : "Android TV";
    }

    String getPin() {
        return pin;
    }

    String getDeviceName() {
        return deviceName;
    }

    boolean isConnected() {
        return cur != null;
    }

    synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                mcLock = wm.createMulticastLock("lancast");
                mcLock.setReferenceCounted(false);
                mcLock.acquire();
            }
        } catch (Throwable t) {
            Log.w(TAG, "multicast lock: " + t);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                tcpLoop();
            }
        }, "lancast-tcp").start();
        new Thread(new Runnable() {
            @Override
            public void run() {
                udpLoop();
            }
        }, "lancast-udp").start();
    }

    void setSink(Sink s) {
        sink = s;
        if (s == null) {
            return;
        }
        Conn c = cur;
        if (c == null) {
            return;
        }
        s.onConnected(c.phoneName);
        if (lastW > 0) {
            s.onSession(lastW, lastH);
        }
        byte[] cfg = lastConfig;
        if (cfg != null) {
            s.onConfig(cfg);
        }
        String t = lastTitle;
        if (t != null) {
            s.onTitle(t);
        }
        requestKeyframe();
    }

    void requestKeyframe() {
        long now = System.currentTimeMillis();
        if (now - lastKeyReq < 1200) {
            return;
        }
        lastKeyReq = now;
        send(Proto.T_NEED_KEYFRAME, null);
    }

    void sendKey(int action, int keycode, int repeat) {
        byte[] b = new byte[9];
        b[0] = (byte) action;
        Proto.put32(b, 1, keycode);
        Proto.put32(b, 5, repeat);
        send(Proto.T_KEY, b);
    }

    void disconnectCurrent() {
        Conn c = cur;
        if (c != null) {
            c.close();
        }
    }

    private void send(final int type, final byte[] payload) {
        final Conn c = cur;
        if (c == null) {
            return;
        }
        sender.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Proto.writeMsg(c.out, type, payload);
                } catch (IOException e) {
                    c.close();
                }
            }
        });
    }

    private void tcpLoop() {
        while (running) {
            try {
                if (tcp == null || tcp.isClosed()) {
                    tcp = new ServerSocket();
                    tcp.setReuseAddress(true);
                    tcp.bind(new InetSocketAddress(Proto.TV_PORT));
                }
                final Socket s = tcp.accept();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handle(s);
                    }
                }, "lancast-conn").start();
            } catch (Throwable t) {
                Log.w(TAG, "tcp loop: " + t);
                try {
                    if (tcp != null) {
                        tcp.close();
                    }
                } catch (IOException ignored) {
                }
                tcp = null;
                sleep(1500);
            }
        }
    }

    private void udpLoop() {
        while (running) {
            try {
                if (udp == null || udp.isClosed()) {
                    udp = new DatagramSocket(null);
                    udp.setReuseAddress(true);
                    udp.bind(new InetSocketAddress(Proto.DISCOVERY_PORT));
                    udp.setBroadcast(true);
                }
                byte[] buf = new byte[256];
                DatagramPacket pk = new DatagramPacket(buf, buf.length);
                udp.receive(pk);
                String msg = new String(pk.getData(), 0, pk.getLength(), UTF8).trim();
                if (Proto.DISCOVER_REQ.equals(msg)) {
                    byte[] resp = (Proto.DISCOVER_RESP + "|" + deviceName + "|" + Proto.TV_PORT).getBytes(UTF8);
                    udp.send(new DatagramPacket(resp, resp.length, pk.getAddress(), pk.getPort()));
                }
            } catch (Throwable t) {
                Log.w(TAG, "udp loop: " + t);
                try {
                    if (udp != null) {
                        udp.close();
                    }
                } catch (Throwable ignored) {
                }
                udp = null;
                sleep(1500);
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static void fail(OutputStream out, String reason) {
        try {
            Proto.writeMsg(out, Proto.T_HELLO_FAIL, reason.getBytes(UTF8));
        } catch (IOException ignored) {
        }
    }

    private void handle(Socket s) {
        Conn c = null;
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(5000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
            OutputStream out = s.getOutputStream();
            int[] t = new int[1];
            byte[] hello = Proto.readMsg(in, t);
            if (t[0] != Proto.T_HELLO) {
                s.close();
                return;
            }
            String[] parts = new String(hello, UTF8).split("\n", -1);
            if (parts.length < 2 || !Proto.MAGIC.equals(parts[0])) {
                fail(out, "协议版本不匹配，请把手机端和电视端都更新到最新版");
                s.close();
                return;
            }
            if (!pin.equals(parts[1].trim())) {
                fail(out, "配对码错误");
                s.close();
                return;
            }
            String phone = parts.length > 2 && parts[2].length() > 0 ? parts[2] : "手机";
            c = new Conn(s, out, phone);
            Conn old = cur;
            cur = c;
            if (old != null) {
                old.close();
            }
            Proto.writeMsg(out, Proto.T_HELLO_OK, deviceName.getBytes(UTF8));
            s.setSoTimeout(15000); // 手机每 3 秒发一次心跳，15 秒没动静就当断线

            lastW = 0;
            lastH = 0;
            lastConfig = null;
            lastTitle = null;

            Sink k = sink;
            if (k == null) {
                launchUi();
            } else {
                k.onConnected(phone);
            }

            while (running && !c.closed) {
                byte[] m = Proto.readMsg(in, t);
                k = sink;
                switch (t[0]) {
                    case Proto.T_SESSION:
                        if (m.length >= 8) {
                            lastW = Proto.i32(m, 0);
                            lastH = Proto.i32(m, 4);
                            if (k != null) {
                                k.onSession(lastW, lastH);
                            }
                        }
                        break;
                    case Proto.T_CONFIG:
                        lastConfig = m;
                        if (k != null) {
                            k.onConfig(m);
                        }
                        break;
                    case Proto.T_FRAME:
                        if (m.length > 9 && k != null) {
                            k.onFrame((m[0] & 1) != 0, Proto.i64(m, 1), m, 9, m.length - 9);
                        }
                        break;
                    case Proto.T_AUDIO_FMT:
                        if (m.length >= 5) {
                            pcm.start(Proto.i32(m, 0), m[4]);
                        }
                        break;
                    case Proto.T_AUDIO:
                        pcm.write(m);
                        break;
                    case Proto.T_TITLE:
                        lastTitle = new String(m, UTF8);
                        if (k != null) {
                            k.onTitle(lastTitle);
                        }
                        break;
                    case Proto.T_STOP:
                        return;
                    default:
                        break; // PING 等
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "connection ended: " + e);
        } finally {
            if (c != null) {
                c.close();
                if (cur == c) {
                    cur = null;
                    pcm.stop();
                    Sink k = sink;
                    if (k != null) {
                        k.onStop();
                    }
                }
            } else {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void launchUi() {
        try {
            Intent i = new Intent(app, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("cast", true);
            app.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "launch ui: " + t);
        }
    }

    private static final class Conn {
        final Socket sock;
        final OutputStream out;
        final String phoneName;
        volatile boolean closed;

        Conn(Socket s, OutputStream o, String name) {
            sock = s;
            out = o;
            phoneName = name;
        }

        void close() {
            closed = true;
            try {
                sock.close();
            } catch (IOException ignored) {
            }
        }
    }
}
