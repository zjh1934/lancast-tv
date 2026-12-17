package com.lancast.tv;

import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** 控制通道：一行一个 JSON，手机 -> 电视；电视也可主动向手机推消息。 */
class ControlServer {
    private static final String TAG = "LanCast/Ctrl";

    interface Callback {
        String onCommand(String line);
        void onPhoneGone();
    }

    private final Callback cb;
    private volatile boolean on;
    private ServerSocket server;
    private Socket phone;
    private volatile PrintWriter writer;
    private Thread acceptThread;

    ControlServer(Callback cb) { this.cb = cb; }

    void start() {
        if (on) return;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new java.net.InetSocketAddress(Protocol.CONTROL_PORT));
        } catch (Exception e) {
            Log.e(TAG, "控制端口被占用", e);
            return;
        }
        on = true;
        acceptThread = new Thread(() -> {
            while (on) {
                try {
                    Socket s = server.accept();
                    s.setTcpNoDelay(true);
                    dropPhone();
                    phone = s;
                    writer = new PrintWriter(new java.io.OutputStreamWriter(
                            s.getOutputStream(), StandardCharsets.UTF_8), true);
                    BufferedReader br = new BufferedReader(new InputStreamReader(
                            s.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while (on && (line = br.readLine()) != null) {
                        try {
                            String reply = cb.onCommand(line);
                            if (reply != null) send(reply);
                        } catch (Exception e) {
                            Log.w(TAG, "命令处理异常", e);
                            send("{\"cmd\":\"error\",\"msg\":\"命令处理失败\"}");
                        }
                    }
                } catch (Exception e) {
                    if (on) Log.d(TAG, "控制连接断开");
                } finally {
                    dropPhone();
                    cb.onPhoneGone();
                }
            }
        }, "lancast-control");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void dropPhone() {
        Socket s = phone;
        phone = null; writer = null;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    boolean isConnected() { return writer != null; }

    synchronized boolean send(String json) {
        PrintWriter w = writer;
        if (w == null) return false;
        w.println(json);
        return !w.checkError();
    }

    void stop() {
        on = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        dropPhone();
        if (acceptThread != null) acceptThread.interrupt();
    }
}
